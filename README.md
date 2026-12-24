# QuizRush — live multiplayer quiz platform

A Kahoot-inspired classroom game with an original interface, built on the existing Java 21 / Spring Boot 3.5 project. Hosts create their own questions, share a six-digit room code, and guide players through timed rounds with score reveals and a final leaderboard.

## Features

- Host studio: build 1–30 four-option questions, select the correct answer and set a 5–120 second limit; a cybersecurity sample is included.
- Join by room code and nickname, with up to 50 participants in a room.
- Live room updates via short polling; lobby, timed question, answer reveal, and final leaderboard states.
- Server-authoritative deadlines, one submission per player per round, host-only controls, and speed-based scoring (500–1,000 points for a correct answer; 0 for wrong or late answers).
- Correct answers and scores are withheld until the round is revealed. Opaque room tokens stay in session storage and request headers rather than invite URLs.
- Responsive layout for both phone and desktop. No sign-up, cloud account, or external API required.

## Run locally

Requirements: Java 21 JDK and an internet connection for the first Maven dependency download. Maven Wrapper is included.

```bash
./mvnw spring-boot:run
```

Windows: `mvnw.cmd spring-boot:run`.

Open **http://localhost:8085**. Create a live room on one browser tab and join with a different browser context (e.g. incognito) using its code. Players on the same trusted LAN may connect to the host's local IP on port 8085; allow the firewall only for the intended network.

Stop with Ctrl+C in the terminal.

### Docker (optional)

```bash
docker compose up --build
# after playing
docker compose down
```

This starts one local container. The Dockerfile uses Java 21 and a non-root runtime user. The app does not start any paid cloud resources.

## Architecture

```text
Browser host / player → Spring MVC JSON API → synchronized room engine
                         ↓                    ↓
                    session token       deadline / round / scores
```

The `LiveQuizService` is a bounded single-node in-memory engine. Rooms expire four hours after creation, with a maximum of 100 concurrent rooms. Restarting the app clears active games and scores. This is a local portfolio lab, not a hardened multi-tenant public deployment. A production version needs authenticated hosts, abuse/rate limits, shared room storage, TLS, and a persistent quiz library. Polling is near-real-time rather than WebSocket streaming.

The previous JPA user scaffolding is retained; the unfinished unauthenticated `/users` CRUD endpoints are disabled by default. Do not enable them without implementing authentication, authorization and password hashing. H2 is used as a local in-memory database to start the application cleanly. An optional MySQL database can be configured through `DB_URL`, `DB_USER`, `DB_PASSWORD`, but live game state is intentionally in memory and not persisted in either database.

## Test

```bash
./mvnw test
```

Test coverage includes end-to-end HTTP room creation/join/play/reveal/finish, source serving, role separation, duplicate answers, server-side deadline, score calculation, stale round actions and input validation.

## Interview walkthrough

Create a room and join from two browser contexts. Start the quiz, submit one correct and one wrong answer, then show the leaderboard. Explain why the backend owns the deadline and scoring, why answers are hidden until reveal, and how the role tokens stop a participant from advancing the game. Mention the current single-node constraint and a future Redis/WebSocket scaling approach.
