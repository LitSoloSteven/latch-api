# Latch API (`latch-api`)

API REST local de Latch (Spring Boot WebMVC 4.1.2, Hibernate 7.4.6.Final, PostgreSQL 42.7.14, JasperReports 7.0.8 y BouncyCastle 1.87), empaquetada como `target/ROOT.war` para Apache Tomcat 11 (con arranque embebido opcional).

## Requisitos previos

- JDK 21 (`JAVA_HOME`).
- PostgreSQL 18 para ejecución real.

El WAR compila sus DTO HTTP desde las fuentes de este proyecto. El escritorio conserva la copia equivalente del contrato en su propio código.

## Configuración

Copiar `.env.example` a `.env` y completar las credenciales de base de datos y el puerto local `LATCH_API_PORT` (la API solo escucha en `127.0.0.1`). Las migraciones SQL `V0`–`V16` están en [`docs/migrations/`](docs/migrations/).

## Despliegue en Tomcat 11

1. Compila con `./mvnw.cmd -B clean verify`.
2. Usa un conector HTTP local con `address="127.0.0.1"` y el puerto elegido, por ejemplo `8090`.
3. Deja disponible el contexto raíz y copia `target/ROOT.war` a `webapps/ROOT.war`.
4. Configura `-Dlatch.env.path` en `CATALINA_OPTS` con la ruta absoluta al `.env` del servidor. El mismo archivo configura PostgreSQL, `LATCH_ADJUNTOS_DIR` y, si hace falta, `LATCH_PG_BIN_DIR`.
5. Inicia Tomcat y consulta `http://127.0.0.1:8090/api/v1/salud` antes de abrir [escritorio Latch](https://github.com/LitSoloSteven/Latch).

## Comandos principales

- Compilar, ejecutar pruebas H2 + `WarDespliegueTomcatIT` y empaquetar `target/ROOT.war`:
  ```powershell
  ./mvnw.cmd -B clean verify
  ```
- Arranque embebido local (o configuración IntelliJ **Latch API**):
  ```powershell
  ./mvnw.cmd compile exec:java
  ```
- Verificación sobre PostgreSQL desechable (nunca `latch_db` ni `latch_demo`):
  ```powershell
  $env:LATCH_TEST_DB_URL = 'jdbc:postgresql://localhost:5432/latch_test'
  $env:LATCH_TEST_DB_USER = 'latch_test'
  $env:LATCH_TEST_DB_PASSWORD = '<contraseña_desechable>'
  ./mvnw.cmd -B verify -Ppostgres
  Remove-Item Env:LATCH_TEST_DB_URL, Env:LATCH_TEST_DB_USER, Env:LATCH_TEST_DB_PASSWORD
  ```
