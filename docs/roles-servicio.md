# Rol técnico de servicio

La plataforma usa `user` y `admin` para personas. El realm de Keycloak también define `service` como **rol técnico** de las cuentas que llaman entre microservicios. Se mantiene como rol de realm porque los servicios actuales lo leen de `realm_access.roles`; el `KeycloakRoleConverter` lo transforma en `ROLE_SERVICE`. No representa un rol de negocio ni un rol contextual del debate.

Esto es una diferencia explícita frente a `Contexto.txt`, que enumera únicamente `user` y `admin` como roles globales. La decisión técnica conserva las llamadas actuales y debe comunicarse y acordarse con la cátedra; no modifica el documento de Contexto.

## Asignación y uso

En el realm local versionado, `user-service`, `debate-service` y `voting-service` son clientes confidenciales con cuentas de servicio. Sus cuentas reciben `service`; los usuarios de demostración no lo reciben. Los clientes de servicio tienen deshabilitado el inicio de sesión interactivo y el flujo de contraseña. Debate obtiene tokens mediante `client_credentials` para llamar a User y Voting; User lo usa para notificar cambios a Debate. La cuenta de Voting está provisionada en el realm local aunque el código actual no configura llamadas salientes con ella.

Las rutas `/internal/**` de los tres servicios requieren `ROLE_SERVICE`; un token con solo `user` o `admin` no alcanza. El gateway deniega `/internal/**` incluso con un token de servicio. Las rutas de aplicación autenticadas de User, Debate y Voting requieren `user` o `admin`; un token que solo tenga `service` no las habilita. Las lecturas declaradas públicas siguen siendo públicas.

El filtro compartido de estado de cuenta no exige `X-Account-Status` a `ROLE_SERVICE`, porque una cuenta técnica no representa una cuenta de usuario sujeta a suspensión. El acceso debe protegerse además con las reglas de cada servicio y la configuración de red; el gateway no debe exponer rutas internas.

## Límites y operación

- La autorización comprueba la firma, el emisor configurado y el rol presente en el token. **No comprueba por separado que el token provenga de `client_credentials`, ni restringe qué cliente de servicio puede llamar a cada endpoint interno.** Todos los tokens válidos con `service` tienen el mismo permiso para las rutas internas.
- No asignar `service` a personas ni incluirlo indirectamente mediante roles compuestos o grupos. Una asignación incorrecta en Keycloak permitiría usar las rutas internas y evitar el filtro de estado de cuenta. Revisar también los alcances y permisos del realm real; el archivo versionado solo describe el entorno local.
- Mantener privados y coordinados los secretos de cada cliente entre Keycloak y `.env`. El realm importado en una instalación existente puede diferir del archivo del repositorio: inspeccionarlo antes de hacer cambios; no borrar la base de Keycloak para actualizarlo.
- Las pruebas comprueban el archivo del realm local y las reglas HTTP de los tres servicios con JWT simulados. El gateway se prueba por separado. Todavía falta comprobar emisión de tokens, asignaciones y llamadas con Keycloak y servicios reales.

Para ejecutar las pruebas específicas desde la raíz:

```bash
mvn -Dtest=ServiceRoleSecurityTest,LocalRealmServiceAccountsTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```
