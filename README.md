# Executor Service

A simple REST service that executes shell commands on remote Kubernetes pods. You send a script, the service spins up a container in Kubernetes, runs the script, and lets you poll for the result.

## How It Works

1. **Send a script** via `POST /api/jobs` with optional CPU and memory requirements
2. **The service saves the job** to the database with status `QUEUED` and returns immediately
3. **In the background**, a thread creates a Kubernetes Job (a container), waits for it to finish, collects the exit code and logs, and updates the database
4. **Poll for status** via `GET /api/jobs/{id}` to see `QUEUED → STARTING → RUNNING → FINISHED/FAILED/TIMED_OUT`

## API

### Submit a job

```
POST /api/jobs
Content-Type: application/json

{
  "script": "echo hello world",
  "cpu": 0.5,
  "memoryMb": 256
}
```

`cpu` and `memoryMb` are optional. The response includes the job ID and initial status (`QUEUED`).

### Check job status

```
GET /api/jobs/{id}
```

Returns the current status, exit code (when finished), and command output.

## Architecture

- **JobController** — Thin REST layer. Accepts requests, delegates to the service.
- **JobService** — Saves the job to the database, then hands off execution to `KubernetesExecutor` asynchronously.
- **KubernetesExecutor** — The core logic. Creates a Kubernetes Job, polls its status in a loop, collects results, updates the DB. Runs on a separate thread pool via Spring's `@Async`.
- **KubernetesGateway** — Interface that abstracts all Kubernetes API calls. The only implementation (`Fabric8KubernetesGateway`) uses the fabric8 Kubernetes client.
- **JobReconciler** — On startup and periodically, finds jobs stuck in active states (`QUEUED`, `STARTING`, `RUNNING`) and re-dispatches them. Recovers from crashes.

## Design Decisions

### KubernetesGateway abstraction

All Kubernetes API calls go through the `KubernetesGateway` interface. The executor never touches the fabric8 client directly.

Why this matters:
- **Testability** — Tests mock the interface and verify all the state machine logic without a real cluster. 
- **Swappability** — You could write a `DockerGateway` or `LocalProcessGateway` to run commands locally instead of on Kubernetes, without changing the executor logic.
- **Clean boundary** — The gateway returns simple snapshot objects (`KubernetesJobSnapshot`, `KubernetesPodSnapshot`) instead of leaking fabric8 types into the business logic.

### Async execution with `@Async`

When a job is submitted, the endpoint returns immediately (`202 Accepted`). The actual Kubernetes work monitoring happens on a background thread pool (`executorJobTaskExecutor`, 4-8 threads). The client polls `GET /api/jobs/{id}` to check progress.

### Atomic status updates

Job status is updated via a single `UPDATE ... WHERE status NOT IN (terminal statuses)` query. This guarantees at the database level that a finished/failed job can never be overwritten, even if two threads race to update the same job.

### In-flight job deduplication

A `ConcurrentHashMap`-based set tracks which jobs have an active thread working on them. If the reconciler tries to re-dispatch a job that's already being monitored, the second call is skipped. This prevents duplicate threads from fighting over the same job.

### Reconciler for crash recovery

If the service restarts while jobs are running, those jobs are stuck in `QUEUED`/`STARTING`/`RUNNING` forever. The `JobReconciler` picks them up on startup and re-dispatches them. It also runs periodically as a safety net.

## Tech Stack

| Component | Choice |
|-----------|--------|
| Language | Kotlin |
| Framework | Spring Boot 4 |
| Database | H2 (file-based) |
| ORM | Spring Data JPA / Hibernate |
| Kubernetes client | fabric8 (7.x) |
| Build | Gradle (Kotlin DSL) |

## Configuration

All settings are in `src/main/resources/application.yml` under the `executor:` prefix:

| Property | Default | Description |
|----------|---------|-------------|
| `executor.namespace` | `default` | Kubernetes namespace for executor pods |
| `executor.image` | `ubuntu:22.04` | Container image used to run scripts |
| `executor.timeout-seconds` | `1800` | Max time (seconds) before a job is marked `TIMED_OUT` |
| `executor.poll-interval-ms` | `2000` | How often the monitoring loop checks Kubernetes |
| `executor.reconcile-enabled` | `true` | Enable/disable the reconciler |
| `executor.reconcile-interval-ms` | `30000` | How often the periodic reconciler runs |

## Running

Requires a Kubernetes cluster accessible via the default kubeconfig (`~/.kube/config`).

```
./gradlew bootRun
```

The H2 console is available at `http://localhost:8080/h2-console` for inspecting the database.

## Tests

```
./gradlew test
```

Tests cover:
- **KubernetesExecutorTest** — All state transitions (success, failure, timeout, pod disappearing, 409 conflict, crash recovery), in-flight deduplication, unexpected exceptions. Uses mocked `KubernetesGateway`.
- **JobServiceTest** — Job submission and retrieval logic.
- **JobControllerTest** — Controller delegates correctly to the service.
- **JobReconcilerTest** — Reconciler dispatches active jobs, respects the enabled flag.
- **CreateJobRequestValidationTest** — Input validation (blank scripts, out-of-range CPU/memory).

## Simplifications

Several things are intentionally kept simple:

- **H2 database** — An embedded file-based database. A production system would use PostgreSQL or similar. H2 is single-writer and not suitable for multi-instance deployments.
- **Polling loop with `Thread.sleep`** — Each active job blocks a thread pool thread for its entire duration. With `maxPoolSize=8`, only 8 jobs can be monitored concurrently. A production system would use Kubernetes watch/informer APIs, or Kotlin coroutines with `delay()`, to avoid blocking threads.
- **No authentication or authorization** — Anyone can submit any script. A real system would need auth, RBAC, and likely network isolation.
- **No input sanitization** — The script is passed directly to `sh -c` inside the container. The container provides some isolation, but a production system would need more safeguards.
- **Single-instance only** — The in-flight tracking (`ConcurrentHashMap`) is local to one JVM. If you run two instances of this service, they can't coordinate. A production system would use distributed locking (e.g., database-level advisory locks, Redis, or a proper job queue).
- **Output stored in DB** — Command output is stored as a `TEXT` column. For large outputs this is wasteful; a production system would stream logs to S3 or a log aggregator.
