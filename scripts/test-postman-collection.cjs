// Prueba local de la colección generada; no envía solicitudes ni necesita Postman.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const root = path.resolve(__dirname, '..');
const collection = JSON.parse(fs.readFileSync(path.join(root, 'postman/collections/debate-platform.postman_collection.json'), 'utf8'));
const environment = JSON.parse(fs.readFileSync(path.join(root, 'postman/environments/local.postman_environment.json'), 'utf8'));
const keys = new Set(environment.values.map(value => value.key));
const requests = collection.item.flatMap(folder => folder.item);
const find = name => {
  const item = requests.find(request => request.name === name);
  assert.ok(item, `Falta la solicitud ${name}`);
  return item;
};
const event = (item, type) => {
  const match = (item.event || []).find(candidate => candidate.listen === type);
  assert.ok(match, `${item.name} no tiene evento ${type}`);
  return match.script.exec.join('\n');
};

for (const request of requests) {
  for (const match of JSON.stringify(request).matchAll(/\{\{([^{}]+)\}\}/g)) {
    assert.ok(keys.has(match[1]), `Variable sin definir: ${match[1]} en ${request.name}`);
  }
  for (const script of request.event || []) new vm.Script(script.script.exec.join('\n'));
}

function run(script, code, response, vars) {
  const pm = {
    environment: {
      set(key, value) { vars.set(key, value); },
      get(key) { return vars.get(key); },
      unset(key) { vars.delete(key); },
    },
    response: { code, json: () => response },
    // Aquí se verifica el efecto de los scripts. Las aserciones pm.test se ejecutan en Postman.
    test() {},
  };
  vm.runInNewContext(script, { pm, atob, Date, JSON, String, Number });
}

for (const name of ['Crear debate presencial casual', 'Crear debate virtual casual (alternativa)']) {
  const item = find(name);
  const vars = new Map([['debate_id', 'anterior'], ['session_id', 'anterior']]);
  run(event(item, 'prerequest'), 0, {}, vars);
  assert.equal(vars.has('debate_id'), false);
  assert.equal(vars.has('session_id'), false);
  assert.ok(Date.parse(vars.get('scheduled_start')) > Date.now() + 60 * 60 * 1000);
  assert.ok(Date.parse(vars.get('scheduled_end')) > Date.parse(vars.get('scheduled_start')));
  run(event(item, 'test'), 201, { id: 'debate-nuevo', state: 'SOLICITADO' }, vars);
  assert.equal(vars.get('debate_id'), 'debate-nuevo');
  vars.delete('debate_id');
  run(event(item, 'test'), 400, { id: 'no-guardar' }, vars);
  assert.equal(vars.has('debate_id'), false);
}

const session = find('Abrir sesión de votación');
const sessionVars = new Map([['session_id', 'anterior']]);
run(event(session, 'prerequest'), 0, {}, sessionVars);
assert.equal(sessionVars.has('session_id'), false);
run(event(session, 'test'), 201, { id: 'sesion-nueva' }, sessionVars);
assert.equal(sessionVars.get('session_id'), 'sesion-nueva');
sessionVars.delete('session_id');
run(event(session, 'test'), 409, { id: 'no-guardar' }, sessionVars);
assert.equal(sessionVars.has('session_id'), false);

const tokenRequest = find('Token - creador');
const tokenVars = new Map([['debater_token', 'anterior'], ['debater_sub', 'anterior']]);
const payload = Buffer.from(JSON.stringify({ sub: 'user-1' })).toString('base64url');
run(event(tokenRequest, 'test'), 200, { access_token: `header.${payload}.signature` }, tokenVars);
assert.equal(tokenVars.get('debater_sub'), 'user-1');
run(event(tokenRequest, 'test'), 401, {}, tokenVars);
assert.equal(tokenVars.has('debater_token'), false);
assert.equal(tokenVars.has('debater_sub'), false);

const baseline = find('Guardar cantidad casual inicial del creador');
const baselineVars = new Map([['category_id', '1'], ['casual_count_before', 'anterior']]);
run(event(baseline, 'test'), 200, { scores: [{ categoryId: 1, casualDebatesCount: 4 }] }, baselineVars);
assert.equal(baselineVars.get('casual_count_before'), '4');
run(event(baseline, 'test'), 404, {}, baselineVars);
assert.equal(baselineVars.has('casual_count_before'), false);

const negative = find('Rechazar virtual rankeado');
const negativeVars = new Map([['debate_id', 'existente'], ['scheduled_start', 'existente']]);
run(event(negative, 'prerequest'), 0, {}, negativeVars);
assert.equal(negativeVars.get('debate_id'), 'existente');
assert.equal(negativeVars.get('scheduled_start'), 'existente');
assert.ok(negativeVars.has('invalid_scheduled_start'));
console.log(`Colección válida: ${requests.length} solicitudes; captura de tokens e IDs comprobada.`);
