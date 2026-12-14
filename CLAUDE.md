# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Repository Overview

Vaadin Flow is the Java framework of Vaadin Platform for building modern web
applications. This is a large, multi-module Maven project that combines
server-side Java components with modern frontend tooling (Vite, TypeScript,
React support).

### Technologies

- Java 21+, Maven
- Jakarta EE (not Java EE), Spring Boot 4 integration
- Jackson for client-server JSON serialization
- Vite for frontend builds, TypeScript for the client engine
- JUnit and Mockito for unit tests, Vaadin TestBench for integration tests

### Key Modules

- `flow-server`: core server-side framework (state tree, `Element`, routing, DI)
- `flow-client`: client-side TypeScript/JavaScript engine
- `flow-data`: data binding and validation
- `flow-html-components`: basic HTML component wrappers
- `flow-plugins`: Maven and Gradle build plugins
- `flow-devloop-daemon`: daemon for the `vaadin-dev` dev loop
- `flow-tests/`: integration test suite
- `vaadin-spring`: Spring Framework integration
- `vaadin-cdi`: CDI integration
- `vaadin-quarkus`: Quarkus extension

See `guidelines/repository.md` for the full module map and
`guidelines/architecture.md` for how the pieces fit together.

## Guidelines & Conventions

Always read `CONVENTIONS.md` in full when **authoring** or **reviewing** code, and before **committing** or **opening a pull request** — it is the canonical list of checkable conventions.

Design and implementation guidelines live in `guidelines/`. Read the chapters mapped in `guidelines/overview.md` selectively for the topics your work touches.

`CONVENTIONS.md` decides and `guidelines/` explains: a rule is written once, in `CONVENTIONS.md`, and a chapter carries its reasoning and links to it. When you add or change guidance, follow the Conventions and Guidelines section of `CONVENTIONS.md`.

The commit message format, the PR description format and the expectations for opening a pull request are in the `commit-and-pr` skill (`.claude/skills/commit-and-pr/SKILL.md`), linked from the Commit & PR Hygiene section of `CONVENTIONS.md`.

## Development Commands

### Building and Testing

```bash
# Build entire project
mvn clean install

# Build without tests (faster)
mvn clean install -DskipTests

# Note: To run tests, omit -DskipTests entirely (not -DskipTests=false)

# Build specific module
mvn clean install -pl flow-server -am

# Run tests for specific module
mvn test -pl flow-server

# Run specific test class
mvn test -Dtest=JacksonCodecTest

# Run specific test method
mvn test -Dtest=JacksonCodecTest#testComplexTypeSerialization

# Run tests matching pattern
mvn test -Dtest="*Codec*Test"

# Install one IT module and what it depends on, without running tests.
# -DskipTests turns off the it-test-modules profile, so turn it on with -P.
mvn install -DskipTests -Pit-test-modules -pl flow-tests/test-default -am

# Run integration tests (automatically starts and stops server)
mvn verify -pl flow-tests/test-root-context

# Run single integration test
mvn verify -pl flow-tests/test-root-context -Dit.test=ExecJavaScriptIT
```

Most modules in `flow-tests/` are only in the reactor through the
`it-test-modules` profile of `flow-tests/pom.xml`, which `-DskipTests`
deactivates. Without `-Pit-test-modules`, `-pl flow-tests/<module>` then fails
with "Could not find the selected project in the reactor". The modules of the
`it-shared-modules` profile are also selected with `-DsharedModules`.
`flow-tests/README.md` lists which profile each module is in.

### Code Quality

```bash
# Format code, must be run before every commit
mvn spotless:apply

# Check code formatting
mvn spotless:check

# Run checkstyle validation
mvn checkstyle:check
```

### Frontend Development

```bash
# Frontend assets are managed by Maven plugins, and Vite dev mode is started
# automatically during development. Manual frontend build (rare):
cd flow-client && npm install && npm run build
```
