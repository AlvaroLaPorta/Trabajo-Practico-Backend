#!/usr/bin/env bash
# Corre el recorrido de postman/README.md de punta a punta vía HTTP real (curl),
# acelerando las esperas de Quartz con los mismos UPDATE SQL directos que usa
# PlatformPostgresIT (ver docs/guia-tecnica-proyecto.md §7). Ningún paso HTTP se
# simula: son requests reales contra Gateway/Keycloak/Postgres de Compose.
#
# Atajo de desarrollo/QA: para la demostración final a la cátedra hay que correr
# el recorrido real sin este atajo, tal como pide postman/README.md.
#
# Requiere: la stack de `docker compose up -d` levantada (gateway, keycloak,
# postgres, redis) y los usuarios demo del realm local sin debates superpuestos.
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
COMPOSE_FILE="${COMPOSE_FILE:-$ROOT_DIR/docker-compose.yml}"

BASE_URL="${BASE_URL:-http://localhost:8080}"
KEYCLOAK_URL="${KEYCLOAK_URL:-http://localhost:8180}"
REALM="${REALM:-cordoba-debates}"
CLIENT_ID="${CLIENT_ID:-debate-platform-postman}"

ADMIN_USER="${ADMIN_USER:-local-admin}"
ADMIN_PASS="${ADMIN_PASS:-Admin-local-2026!}"
CREATOR_USER="${CREATOR_USER:-debater-one}"
CREATOR_PASS="${CREATOR_PASS:-Debater-local-2026!}"
SECOND_USER="${SECOND_USER:-debater-two}"
SECOND_PASS="${SECOND_PASS:-Debater-local-2026!}"
MEDIATOR_USER="${MEDIATOR_USER:-mediator-one}"
MEDIATOR_PASS="${MEDIATOR_PASS:-Mediator-local-2026!}"
VOTER_USER="${VOTER_USER:-voter-one}"
VOTER_PASS="${VOTER_PASS:-Voter-local-2026!}"

CATEGORY_ID="${CATEGORY_ID:-1}"
DB_USER="${DB_USER:-debates}"
DB_NAME="${DB_NAME:-debates}"

log() { echo; echo "== $* =="; }
info() { echo "   $*"; }
fail() { echo "FALLÓ: $*" >&2; exit 1; }

need_cmd() { command -v "$1" >/dev/null 2>&1 || fail "falta '$1' en el PATH"; }
need_cmd curl
need_cmd jq
need_cmd docker

if docker compose version >/dev/null 2>&1; then
  COMPOSE=(docker compose -f "$COMPOSE_FILE")
elif command -v docker-compose >/dev/null 2>&1; then
  COMPOSE=(docker-compose -f "$COMPOSE_FILE")
else
  fail "no se encontró 'docker compose' ni 'docker-compose'"
fi

sql_exec() { "${COMPOSE[@]}" exec -T postgres psql -U "$DB_USER" -d "$DB_NAME" -c "$1" >/dev/null; }
sql_scalar() { "${COMPOSE[@]}" exec -T postgres psql -U "$DB_USER" -d "$DB_NAME" -tAc "$1" | tr -d '[:space:]'; }

jwt_sub() {
  local payload
  payload=$(echo "$1" | cut -d. -f2)
  payload="${payload//-/+}"; payload="${payload//_//}"
  case $(( ${#payload} % 4 )) in
    2) payload="${payload}==" ;;
    3) payload="${payload}=" ;;
  esac
  echo "$payload" | base64 -d 2>/dev/null | jq -r .sub
}

get_token() {
  local user="$1" pass="$2" resp token
  resp=$(curl -sS -X POST "${KEYCLOAK_URL}/realms/${REALM}/protocol/openid-connect/token" \
    -H 'Content-Type: application/x-www-form-urlencoded' \
    --data-urlencode "grant_type=password" \
    --data-urlencode "client_id=${CLIENT_ID}" \
    --data-urlencode "username=${user}" \
    --data-urlencode "password=${pass}")
  token=$(echo "$resp" | jq -r '.access_token // empty')
  [[ -n "$token" ]] || fail "no se obtuvo token para $user. Respuesta de Keycloak: $resp"
  echo "$token"
}

# req METHOD PATH TOKEN BODY STATUS_ESPERADO -> deja el cuerpo de la respuesta en $RESP_BODY
req() {
  local method="$1" path="$2" token="$3" body="$4" expected="$5"
  local tmp args code
  tmp=$(mktemp)
  args=(-sS -o "$tmp" -w '%{http_code}' -X "$method" "${BASE_URL}${path}" -H 'Content-Type: application/json')
  [[ -n "$token" ]] && args+=(-H "Authorization: Bearer $token")
  [[ -n "$body" ]] && args+=(-d "$body")
  code=$(curl "${args[@]}")
  RESP_BODY=$(cat "$tmp"); rm -f "$tmp"
  if [[ "$code" != "$expected" ]]; then
    fail "$method $path -> esperaba $expected, recibí $code. Respuesta: $RESP_BODY"
  fi
}

# poll_debate FILTRO_JQ VALOR_ESPERADO DESCRIPCION INTENTOS ESPERA_S
poll_debate() {
  local filter="$1" expected="$2" desc="$3" tries="$4" sleep_s="$5" i value tmp code
  for ((i = 1; i <= tries; i++)); do
    tmp=$(mktemp)
    code=$(curl -sS -o "$tmp" -w '%{http_code}' "${BASE_URL}/api/v1/debates/${DEBATE_ID}")
    if [[ "$code" == "200" ]]; then
      value=$(jq -r "$filter" "$tmp")
      rm -f "$tmp"
      if [[ "$value" == "$expected" ]]; then
        info "$desc: OK ($value)"
        return 0
      fi
    else
      rm -f "$tmp"
    fi
    sleep "$sleep_s"
  done
  fail "tiempo de espera agotado para: $desc"
}

poll_sql_count() {
  local query="$1" desc="$2" tries="$3" sleep_s="$4" i count
  for ((i = 1; i <= tries; i++)); do
    count=$(sql_scalar "$query")
    [[ "$count" =~ ^[1-9] ]] && { info "$desc: OK"; return 0; }
    sleep "$sleep_s"
  done
  fail "tiempo de espera agotado para: $desc"
}

START_TS=$(date +%s)

log "Chequeo de conectividad"
curl -sSf "${KEYCLOAK_URL}/realms/${REALM}/protocol/openid-connect/certs" >/dev/null \
  || fail "no se pudo contactar Keycloak en ${KEYCLOAK_URL} (¿está levantado 'docker compose up -d'?)"
curl -sSf "${BASE_URL}/api/v1/categories" >/dev/null \
  || fail "no se pudo contactar el Gateway en ${BASE_URL} (¿está levantado 'docker compose up -d'?)"
"${COMPOSE[@]}" exec -T postgres pg_isready -U "$DB_USER" -d "$DB_NAME" >/dev/null \
  || fail "Postgres no responde en el contenedor del compose"
info "Gateway, Keycloak y Postgres responden."

log "1. Autenticación y perfiles"
req GET "/api/v1/users/me" "" "" "401"
info "Sin token: 401 OK"

ADMIN_TOKEN=$(get_token "$ADMIN_USER" "$ADMIN_PASS")
CREATOR_TOKEN=$(get_token "$CREATOR_USER" "$CREATOR_PASS")
SECOND_TOKEN=$(get_token "$SECOND_USER" "$SECOND_PASS")
MEDIATOR_TOKEN=$(get_token "$MEDIATOR_USER" "$MEDIATOR_PASS")
VOTER_TOKEN=$(get_token "$VOTER_USER" "$VOTER_PASS")

ADMIN_SUB=$(jwt_sub "$ADMIN_TOKEN")
CREATOR_SUB=$(jwt_sub "$CREATOR_TOKEN")
SECOND_SUB=$(jwt_sub "$SECOND_TOKEN")
MEDIATOR_SUB=$(jwt_sub "$MEDIATOR_TOKEN")
VOTER_SUB=$(jwt_sub "$VOTER_TOKEN")
info "Tokens y sub obtenidos para admin, creador, segundo debatiente, mediador y votante."

for pair in "admin:$ADMIN_TOKEN" "creador:$CREATOR_TOKEN" "segundo debatiente:$SECOND_TOKEN" "mediador:$MEDIATOR_TOKEN" "votante:$VOTER_TOKEN"; do
  name="${pair%%:*}"; token="${pair#*:}"
  req GET "/api/v1/users/me" "$token" "" "200"
  info "Perfil provisionado: $name"
done

log "2. Preparación"
req PUT "/api/v1/mediators/curated/${MEDIATOR_SUB}" "$CREATOR_TOKEN" "" "403"
info "Sin rol admin: 403 OK"

req PUT "/api/v1/mediators/curated/${MEDIATOR_SUB}" "$ADMIN_TOKEN" "" "204"
info "Mediador habilitado por admin"

AVAILABLE_FROM=$(date -u -d '-1 minute' +%Y-%m-%dT%H:%M:%S.000Z)
AVAILABLE_UNTIL=$(date -u -d '+6 hours' +%Y-%m-%dT%H:%M:%S.000Z)
req PUT "/api/v1/mediators/me/availability" "$MEDIATOR_TOKEN" \
  "{\"intervals\":[{\"availableFrom\":\"${AVAILABLE_FROM}\",\"availableUntil\":\"${AVAILABLE_UNTIL}\"}]}" "200"
info "Disponibilidad del mediador configurada"

log "3. Crear e inscribir (debate virtual, evita el geofence del check-in presencial)"
SCHEDULED_START=$(date -u -d '+65 minutes' +%Y-%m-%dT%H:%M:%S.000Z)
SCHEDULED_END=$(date -u -d '+125 minutes' +%Y-%m-%dT%H:%M:%S.000Z)
req POST "/api/v1/debates" "$CREATOR_TOKEN" \
  "{\"title\":\"Debate script rápido\",\"categoryId\":${CATEGORY_ID},\"ranked\":false,\"format\":\"VIRTUAL\",\"meetingUrl\":\"https://example.org/room\",\"scheduledStart\":\"${SCHEDULED_START}\",\"scheduledEnd\":\"${SCHEDULED_END}\"}" \
  "201"
DEBATE_ID=$(echo "$RESP_BODY" | jq -r .id)
[[ "$(echo "$RESP_BODY" | jq -r .state)" == "SOLICITADO" ]] || fail "el debate no quedó en SOLICITADO: $RESP_BODY"
info "Debate creado: $DEBATE_ID"

req POST "/api/v1/debates" "$CREATOR_TOKEN" \
  "{\"title\":\"Virtual rankeado\",\"categoryId\":${CATEGORY_ID},\"ranked\":true,\"format\":\"VIRTUAL\",\"meetingUrl\":\"https://example.org/room\",\"scheduledStart\":\"${SCHEDULED_START}\",\"scheduledEnd\":\"${SCHEDULED_END}\"}" \
  "400"
info "Virtual rankeado rechazado: 400 OK (control negativo, no toca el debate activo)"

req POST "/api/v1/debates/${DEBATE_ID}/join" "$SECOND_TOKEN" "" "201"
info "Segundo debatiente inscripto"
req POST "/api/v1/debates/${DEBATE_ID}/join" "$SECOND_TOKEN" "" "409"
info "Inscripción duplicada rechazada: 409 OK"

req PUT "/api/v1/debates/${DEBATE_ID}/stance" "$CREATOR_TOKEN" \
  '{"posture":"La inversión pública debe priorizar educación."}' "200"
info "Postura del creador definida"

log "4. Esperar asignación de mediador y PROGRAMADO (acelerado por SQL, como PlatformPostgresIT)"
poll_debate '.debate.mediatorSub' "$MEDIATOR_SUB" "mediador de prueba asignado" 15 3

sql_exec "UPDATE db_debate.debate SET scheduled_start = now() + interval '10 minutes' WHERE id = '${DEBATE_ID}';"
poll_debate '.debate.state' "PROGRAMADO" "estado PROGRAMADO" 15 3

log "5. Audiencia y asistencia"
MEDIATOR_TOKEN=$(get_token "$MEDIATOR_USER" "$MEDIATOR_PASS")
VOTER_TOKEN=$(get_token "$VOTER_USER" "$VOTER_PASS")

req PUT "/api/v1/votes/debates/${DEBATE_ID}/subscription" "$VOTER_TOKEN" '{"role":"VOTER"}' "200"
info "Votante inscripto"

for sub in "$MEDIATOR_SUB" "$CREATOR_SUB" "$SECOND_SUB"; do
  req POST "/api/v1/debates/${DEBATE_ID}/check-in/manual" "$MEDIATOR_TOKEN" "{\"attendeeSub\":\"${sub}\"}" "201"
done
info "Asistencia manual registrada: mediador, creador y segundo debatiente"

sql_exec "UPDATE db_debate.debate SET scheduled_start = now() - interval '1 second' WHERE id = '${DEBATE_ID}';"
poll_debate '.debate.state' "EN_CURSO" "estado EN_CURSO" 15 3

log "6. Votación y resultado"
req GET "/api/v1/users/${CREATOR_USER}" "" "" "200"
CASUAL_BEFORE=$(echo "$RESP_BODY" | jq -r --arg cat "$CATEGORY_ID" \
  '([.scores[]? | select((.categoryId|tostring) == $cat)] | first | .casualDebatesCount) // 0')
info "Debates casuales del creador antes de finalizar: $CASUAL_BEFORE"

MEDIATOR_TOKEN=$(get_token "$MEDIATOR_USER" "$MEDIATOR_PASS")
VOTER_TOKEN=$(get_token "$VOTER_USER" "$VOTER_PASS")

req POST "/api/v1/debates/${DEBATE_ID}/voting-sessions" "$MEDIATOR_TOKEN" '{"durationMinutes":1}' "201"
SESSION_ID=$(echo "$RESP_BODY" | jq -r .id)
info "Sesión de votación abierta (1 minuto): $SESSION_ID"

req POST "/api/v1/votes" "$VOTER_TOKEN" \
  "{\"sessionId\":\"${SESSION_ID}\",\"voteType\":\"DEBATTER\",\"targetUserSub\":\"${SECOND_SUB}\"}" "201"
info "Voto al segundo debatiente registrado"
req POST "/api/v1/votes" "$VOTER_TOKEN" \
  "{\"sessionId\":\"${SESSION_ID}\",\"voteType\":\"DEBATTER\",\"targetUserSub\":\"${SECOND_SUB}\"}" "409"
info "Voto duplicado rechazado: 409 OK"

req POST "/api/v1/votes" "$VOTER_TOKEN" \
  "{\"sessionId\":\"${SESSION_ID}\",\"voteType\":\"MEDIATOR\",\"targetUserSub\":\"${MEDIATOR_SUB}\"}" "201"
info "Voto al mediador registrado"

req POST "/api/v1/debates/${DEBATE_ID}/close" "$MEDIATOR_TOKEN" "" "204"
info "Discusión cerrada"

log "Esperando el cierre y recuento real de la sesión (~70-90s: 1 min + hasta 10s de Quartz)"
poll_sql_count "select count(*) from db_voting.vote_result where debate_id = '${DEBATE_ID}';" \
  "recuento final disponible" 24 5

VOTER_TOKEN=$(get_token "$VOTER_USER" "$VOTER_PASS")
RATED=0
for _ in 1 2 3 4; do
  if curl -sS -o /tmp/mediator-rating.$$ -w '%{http_code}' -X POST "${BASE_URL}/api/v1/votes/debates/${DEBATE_ID}/mediator-rating" \
      -H 'Content-Type: application/json' -H "Authorization: Bearer $VOTER_TOKEN" -d '{"rating":5}' | grep -q '^201$'; then
    RATED=1; rm -f /tmp/mediator-rating.$$; break
  fi
  rm -f /tmp/mediator-rating.$$
  sleep 5
done
[[ "$RATED" == "1" ]] || fail "no se pudo calificar al mediador (¿todavía 409 tras el recuento?)"
info "Mediador calificado"

sql_exec "UPDATE db_voting.vote_result SET calculated_at = now() - interval '11 minutes' WHERE debate_id = '${DEBATE_ID}';"
poll_debate '.debate.state' "FINALIZADO" "estado FINALIZADO" 15 3

req GET "/api/v1/users/${CREATOR_USER}" "" "" "200"
CASUAL_AFTER=$(echo "$RESP_BODY" | jq -r --arg cat "$CATEGORY_ID" \
  '([.scores[]? | select((.categoryId|tostring) == $cat)] | first | .casualDebatesCount) // 0')
[[ "$CASUAL_AFTER" -eq $((CASUAL_BEFORE + 1)) ]] \
  || fail "el contador casual no aumentó: antes=$CASUAL_BEFORE, después=$CASUAL_AFTER"
info "Contador casual del creador: $CASUAL_BEFORE -> $CASUAL_AFTER"

END_TS=$(date +%s)
log "Recorrido completo en $((END_TS - START_TS))s (debate_id=${DEBATE_ID})"
echo "Recordatorio: esto acelera las esperas por SQL para desarrollo/QA (docs/guia-tecnica-proyecto.md §7)."
echo "Para la demostración a la cátedra, correr el recorrido real de postman/README.md sin este atajo."
