# AGENTS.md

Instructions for AI coding agents (Claude Code, Copilot, Codex, Cursor, …) and humans working in
this repository. `CLAUDE.md` only points here: edit this file.
Personal, uncommitted instructions belong in `CLAUDE.local.md` (git-ignored).
For background on the adapter and its SPIs, see [`README.md`](README.md).

## Project in one paragraph

The KADAI Adapter (Apache 2.0, Maven group `io.kadai`) synchronizes tasks between
[KADAI](https://github.com/kadai-io/kadai) and an external workflow system – Camunda 7 and
Camunda 8. The core (`kadai-adapter`) runs scheduled jobs and talks to the external system through
the **SystemConnector SPI** and to KADAI through the **KadaiConnector SPI**. For Camunda 7, the
connector reads events from an outbox (Transactional Outbox Pattern) that a listener plugin writes inside
the Camunda engine. The adapter depends on the KADAI library of the same major/minor line
(`version.kadai` in the root `pom.xml`, a `-SNAPSHOT` on `master`).

## Repository map

| Path                                                                     | What lives there                                                                                        |
| ------------------------------------------------------------------------ | ------------------------------------------------------------------------------------------------------- |
| `kadai-adapter`                                                          | The core: scheduled jobs, `systemconnector`/`kadaiconnector` with their `api` and `spi`, health         |
| `kadai-adapter-kadai-connector`                                          | KadaiConnector implementation (KADAI Java API, direct DB access)                                        |
| `kadai-adapter-spring-boot-test`                                         | Test kernel (`@KadaiAdapterSpringBootTest`) for integration tests of adapter plugins                    |
| `kadai-adapter-camunda7-parent/kadai-adapter-camunda-system-connector`   | Camunda 7 SystemConnector (Camunda REST API + outbox REST)                                              |
| `kadai-adapter-camunda7-parent/kadai-adapter-camunda-listener`           | Camunda 7 engine plugin: task / parse listeners, outbox schema creator (`sql/{h2,postgres,db2,oracle}`) |
| `kadai-adapter-camunda7-parent/kadai-adapter-camunda-outbox-rest*`       | Outbox REST service (JAX-RS) and its Spring Boot starter                                                |
| `kadai-adapter-camunda7-parent/kadai-adapter-camunda-spring-boot-test`   | End-to-end tests with Camunda 7 in Testcontainers, run against H2, PostgreSQL, Oracle and DB2           |
| `kadai-adapter-camunda7-parent/*example*`, `camunda-outbox-example-boot` | Runnable examples (adapter, OAuth2, process application, outbox)                                        |
| `kadai-adapter-camunda8-parent/kadai-adapter-camunda-8-system-connector` | Camunda 8 SystemConnector                                                                               |
| `kadai-adapter-camunda8-parent/*example*`                                | Runnable Camunda 8 examples (default, global user task listener, multi-tenancy)                         |
| `migration-scripts/`                                                     | Upgrade helpers for users, e.g. `12.0.0/migrate_properties.py`                                          |
| `ci/`                                                                    | Version scripts, SonarCloud coverage aggregation                                                        |
| `qa/`                                                                    | Checkstyle config, git hooks, IntelliJ / Eclipse formatter                                              |

The user documentation is **not** in this repository: it lives in
[`kadai-io/kadai-doc`](https://github.com/kadai-io/kadai-doc) (`docs/user-guide/adapter/`), see
[Documentation](#documentation).

## Commands

Always use the Maven wrapper `./mvnw`, never a global `mvn`. Java 21 (CI also tests with Java 25).

```bash
# Compile and install everything, no tests
./mvnw -B install -DskipTests -Djacoco.skip -T 1C

# Build one module and the modules it depends on
./mvnw -B install -pl :kadai-adapter-camunda-system-connector -am -DskipTests

# Test one module, exactly what CI runs per module
./mvnw -B verify -pl :kadai-adapter

# One test class / method
./mvnw -B test -pl :kadai-adapter -Dtest=ArchitectureTest
./mvnw -B test -pl :kadai-adapter -Dtest='ArchitectureTest#noMethodsShouldUsePrintln'

# Camunda 7 end-to-end tests against another database (H2 by default)
DB=POSTGRES ./mvnw -B verify -pl :kadai-adapter-camunda-spring-boot-test
DB=ORACLE ./mvnw -B verify -pl :kadai-adapter-camunda-spring-boot-test
DB=DB2 ./mvnw -B verify -pl :kadai-adapter-camunda-spring-boot-test
```

- The Camunda 7 end-to-end tests and the Camunda 8 tests (`camunda-process-test`) start containers
  via Testcontainers: they need Docker.
- `master` builds against a KADAI `-SNAPSHOT`, which Maven resolves from the Sonatype snapshot
  repository. If your change needs an unreleased KADAI change, build KADAI first
  (`./mvnw -B install -DskipTests` in a `kadai-io/kadai` checkout) and say so in the PR.
- Checkstyle runs in the build and **fails it on every warning**. Do not rely on `-Dcheckstyle.skip`.

### Before you push

Run `./mvnw -B verify -pl :<module>` for every module you changed **and the modules that depend on
it** (CI computes the same set in its `detect_changes` job). For SQL / outbox changes, also run
`kadai-adapter-camunda-spring-boot-test` with `DB=POSTGRES`, `DB=ORACLE` and `DB=DB2` when Docker is
available. If you could not run something (no Docker, no network, …), say so in the PR instead of
claiming it passed.

## Code conventions

### Java

- **Google Java Style**, enforced by Checkstyle ([`qa/checkstyle/checkstyle.xml`](qa/checkstyle/checkstyle.xml)),
  100-column limit. Format with google-java-format (version: `version.google-java-format` in the root
  `pom.xml`); formatter schemes for IntelliJ and Eclipse are in `qa/`.
- **License header:** every new `.java` file starts with the Apache 2.0 header used across the
  repository (`Copyright [<current year>] [envite consulting GmbH]`, copy it from an existing file).
- **The core stays system-agnostic:** nothing in `kadai-adapter` may mention Camunda or the outbox
  (`ArchitectureTest` rejects class, method and field names containing `camunda` or `outbox`).
  Camunda specifics belong in the connector modules.
- **SPIs are a contract.** `io.kadai.adapter.systemconnector.{api,spi}` and
  `io.kadai.adapter.kadaiconnector.{api,spi}` are implemented by downstream projects: changing them
  needs a deprecation path and a release note.
- **Configuration** is strongly typed under the `kadai-adapter.*` prefix. Renaming or removing a
  property is a breaking change: add a release note and extend or add a script in
  `migration-scripts/`.
- **Outbox SQL** (Camunda 7 listener and outbox REST) has to work on H2, PostgreSQL, Oracle and DB2;
  each database has its own schema file and `*SqlProvider`.

### Tests

- JUnit 5 and AssertJ only. No JUnit 4, no `org.junit.jupiter.api.Assertions`.
- Rules enforced by the `ArchitectureTest` classes:
  - test classes and test methods are package-private,
  - test methods are named `should_<Behaviour>[_When_<Condition> | _For_<Subject>]`, each part
    starting with an upper-case letter and containing no further underscores (regex:
    `^should_[A-Z][^_]+(_(For|When)_[A-Z][^_]+)?$`), e.g. `should_ClaimReferencedTask_When_KadaiTaskIsClaimed`,
  - no `Thread.sleep` (wait for conditions instead), no `println`.
- Put a test where it fits best: unit tests next to the code, end-to-end scenarios in
  `kadai-adapter-camunda-spring-boot-test` (Camunda 7) or the Camunda 8 modules.
- Every bug fix comes with a test that fails without the fix. Never skip, `@Disabled` or weaken a
  test to get CI green.
- The SonarCloud quality gate (coverage on new code, no new issues) must pass.

## Git workflow

Every change starts from a **GitHub issue** in `kadai-io/KadaiAdapter`. These rules are mandatory
for **everyone, regardless of the tool or agent harness** you work with. If your harness proposes or
checks out a branch with another name (e.g. `claude/…`, `copilot/…`, `codex/…`), rename it before
the first push.

### Issue status

Issues use GitHub's built-in issue status (`Backlog`, `Todo`, `In progress`, `In review`, `Done`),
not a project board. Set it to `In progress` when you start working on an issue and to `In review`
when its PR leaves draft, e.g.
`gh api -X PATCH repos/kadai-io/KadaiAdapter/issues/<issue> -f status="In review"`.

### Branches

Branch off `master`:

| Kind           | Pattern                         | Example                                                    |
| -------------- | ------------------------------- | ---------------------------------------------------------- |
| Feature / task | `task/#<issue>-<kebab-summary>` | `task/#546-filter-c7-outbox-events-by-engine-before-fetch` |
| Bug fix        | `fix/#<issue>-<kebab-summary>`  | `fix/#543-sonatype-maven-credential-origin`                |

`auto/…`, `release/…` and `dependabot/…` branches are created by bots and the release pipeline
only.

### Commits

- Enable the hooks once per clone: `git config core.hooksPath qa/hooks`. `commit-msg` checks the
  message format, `pre-commit` runs google-java-format on the staged Java files. Both need network
  access; without it, Checkstyle still catches format violations.
- Message format:

  ```text
  Closes #<issue> - <What the change does, imperative, sentence case>
  ```

  Several commits on a branch are fine: PRs are **squash-merged** with the PR title as subject.

- Never force-push `master` or `release/*`, never rewrite someone else's branch. Do not bump project
  or KADAI versions by hand: the release pipeline (`ci/change_version.sh`) and its version-bump PRs
  do. Release tags have the form `<adapter-version>/<kadai-version>`.

### Pull requests

- **Title** = the future squash commit subject: `Closes #<issue> - <Imperative summary>`,
  e.g. `Closes #574 - Replace removed Camunda 7 Docker image`.
- One issue per PR. Unrelated findings go to "Noticed, not changed" or into a new issue.
- **Open the PR as a draft** and keep it a draft until it is done: CI green, no SonarCloud findings,
  no open questions, the docs PR (if needed) open and linked. Only then mark it ready for review.
- **Description:** write it **above** the `<!-- if needed please write above the given line -->`
  marker of [`.github/pull_request_template.md`](.github/pull_request_template.md), with these sections:
  - `## What`: the problem and the change, file by file where it helps,
  - `## Things worth a look`: risky spots and non-obvious decisions,
  - `## Verification`: the commands you ran and their results, and what you did **not** verify,
  - `## Noticed, not changed`: adjacent problems left for later.
- **Definition of Done:** tick only what is true:
  - the issue is linked and its status is `In review`,
  - the SonarCloud quality gate passes,
  - the link to the docs PR (see below), or why none is needed,
  - **release notes**, indented below the last checkbox, for anything users or operators must know:
    SPI changes, outbox schema changes, renamed or new properties, changed defaults, security fixes.
- CI only builds and tests the modules affected by the change (and their dependents). The nightly
  run and a manual `workflow_dispatch` test everything.
- Agents never approve or merge PRs.

## Documentation

> [!IMPORTANT]
> **A change that affects the documentation is not done without a docs PR.**
> If your change alters anything described on [kadai.io](https://kadai.io/) – SPIs, configuration
> properties, health endpoints, supported Camunda versions or databases, setup steps, behaviour visible
> to users – you **must** also open a PR in [`kadai-io/kadai-doc`](https://github.com/kadai-io/kadai-doc)
> yourself and link it in the Definition of Done of the adapter PR. Until that docs PR exists, the
> adapter PR stays a draft.

For the docs PR:

- Change `docs/` (the current version) on `main`, usually `docs/user-guide/adapter/`;
  `versioned_docs/` are released versions.
- Reference the adapter issue: title `Closes adapter#<issue> - <Imperative summary>`, branch
  `task/adapter#<issue>-<kebab-summary>`.
- Link back to the adapter PR in its description.

If no docs change is needed, say so in the Definition of Done.

Docs inside this repository (`README.md`, `migration-scripts/*/README.md`, this file) are updated in
the same PR as the change that makes them stale.

## Glossary

- **Referenced task**: the task in the external system (e.g. a Camunda user task) that a KADAI task
  mirrors.
- **SystemConnector / KadaiConnector**: the two SPIs, loaded via `ServiceLoader`, that connect the
  adapter to the external system and to KADAI.
- **Outbox**: tables written by the Camunda 7 listener in the Camunda engine's transaction and read by
  the adapter through the outbox REST service.
- **Callback state**: state on the KADAI task that tracks whether a claim / completion has been
  propagated back to the external system.
