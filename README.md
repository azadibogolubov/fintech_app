# AEP evidence chain demo (ideation only)

Java evidence service + React client. In-memory, throwaway keys, not for production.

<img src="img/architecture.png" alt="System architecture: clients, Spring Boot service, plain-Java core, and storage" width="500">

_Architecture: clients call the Spring Boot service, which uses a plain-Java core and writes every artifact to an append-only SQLite ledger._

### Start

<img src="img/start.png" alt="UI before any steps are added" width="500">

_A new transaction with no artifacts yet._

### Completed

<img src="img/completed.png" alt="UI after all eight artifacts, sealed and verified" width="500">

_All eight artifacts added: chain valid, sealed, protocols verified._

    # terminal 1, either backend (same API, the UI works with both):
    cd server && java AepServer.java            # plain JDK 21+, no dependencies, http://localhost:8080
    cd server-spring && mvn spring-boot:run     # Spring Boot 3.3, Java 21, http://localhost:8080
    cd server-spring && mvn test                # JUnit tests for the evidence core

    # terminal 2 (Node 18+)
    cd ui && npm install && npm run dev         # http://localhost:5173

API (all /chains responses are the full chain view; guard rejections return 409 {"error":...}; see API docs below):

    POST /chains                      new transaction
    POST /chains/{id}/next            append the next artifact
    POST /chains/{id}/run-all         append all remaining
    POST /chains/{id}/tamper?rehash=  edit cart total (true = also recompute hash)
    POST /chains/{id}/undo            restore the edited artifact
    POST /chains/{id}/append?type=cart  attempt a write after the seal (rejected)
    GET  /chains/{id}                 current state and verification

PAP (Poppy) and A2A wrappers are extensions, not in AEP v1.0.1.

## server-spring layout

    core/  Json, Crypto, TrustStore, Artifact, EvidenceChain (writer + guards), ChainVerifier, DemoScenario
           pure Java, no Spring or Jackson dependency; this is the part to harden or swap for real adapters
    web/   AepApplication, ChainService (in-memory demo sessions), ChainController, ApiExceptionHandler, ChainView

Status: the core classes were compiled and exercised with plain Java. The Spring layer (web/, pom.xml) was
written but not built, because Maven Central was unreachable where this was authored.

## Append-only ledger (server-spring only)

Every artifact is written to SQLite (`data/aep-ledger.db`, set `aep.ledger.path` to move it) as it is created.
"Write-only" here means append-only: inserts succeed, and UPDATE and DELETE are refused by database triggers, so
raw SQL cannot rewrite history either. Triggers in `src/main/resources/ledger-schema.sql` also enforce:
contiguous sequence numbers, `previous_hash` matching the preceding row, nothing but fulfillment after the seal,
and one seal per chain that must point at the authorization artifact.

    GET  /ledger                   transaction summaries (view: transaction_summary)
    GET  /ledger/{id}              stored rows, verified independently of the live chain
    POST /ledger/{id}/try-update   raw UPDATE; the database refuses it (409)

Demo tie-in: "Edit cart total" tampers only the in-memory chain. The ledger copy stays valid, and the UI shows
"Live chain differs from ledger".

Verified: the schema and all triggers (Python sqlite3, 11 checks), the JSON parser round trip, and compilation of
the store against the JDK's java.sql API. Not verified: running the Java store against a real SQLite driver, and
the Spring layer. Known demo gaps: the in-memory chain is appended before the ledger write (a real service writes
the ledger first and treats it as the source of truth), and SQLite triggers stop SQL-level edits but not someone
replacing the database file, so a production store needs external anchoring or write-once storage.

## API docs (Swagger / OpenAPI)

Two ways to get Swagger UI, both describing the same API:

1. Live from the Spring app (springdoc-openapi 2.6.0), after `mvn spring-boot:run`:
   - Swagger UI: http://localhost:8080/swagger-ui.html
   - Generated spec: http://localhost:8080/v3/api-docs (JSON) or /v3/api-docs.yaml
2. Static, no app needed to read it: `server-spring/docs/openapi.yaml` (OpenAPI 3.1).
   - Load the file into https://editor.swagger.io, Postman, or any OpenAPI tool, or
   - Open the bundled `docs/swagger-ui.html`: serve the folder and browse to it
     (`cd server-spring/docs && python3 -m http.server 8000`, then http://localhost:8000/swagger-ui.html).
     It loads Swagger UI 5.17.14 from the jsDelivr CDN. "Try it out" calls http://localhost:8080;
     the Spring app allows any origin for GET and POST (demo only), and so does the plain-JDK server.

The /ledger operations exist on the Spring backend only; the plain-JDK server returns 404 for them.
The hand-written spec is the contract. If you change a controller or response record, update it too, and compare it
with /v3/api-docs.

Status: `openapi.yaml` passes OpenAPI 3.1 validation, and the plain-JDK server's responses for every /chains
operation (11 calls, including the 404 and 409 cases) validate against its schemas. Not verified: springdoc's
generated output (the Spring layer is unbuilt) and the ledger schemas against live responses. The
`ModelResolver` bean in `OpenApiConfig` is there so generated field names follow the snake_case setting; confirm
that in /v3/api-docs on first run.

### Troubleshooting: Whitelabel 404 on Swagger

Whitelabel means Spring is running but nothing is mapped at that URL. Check in this order:

1. `curl -i http://localhost:8080/v3/api-docs`. A 200 means springdoc is loaded; open
   http://localhost:8080/swagger-ui.html (a bare http://localhost:8080 now redirects there).
2. A 404 there means springdoc is not on the classpath: you are running a stale build. Run `mvn clean spring-boot:run`
   (in an IDE, reload the Maven project first) and confirm the startup log has no dependency errors.
3. A 500 there usually means a Spring Boot / springdoc version mismatch. springdoc 2.6.0 matches Spring Boot 3.3.x;
   Boot 3.4 and later need a newer springdoc 2.x.
4. The docs/ folder is not served by the Spring app. Serve it separately (see API docs above) or use the URLs above.
