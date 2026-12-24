package com.quiz.live;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** A bounded, in-memory game engine for a single application instance. */
@Service
public class LiveQuizService {
    private static final int MAX_ROOMS = 100, MAX_PLAYERS = 50, MAX_QUESTIONS = 30;
    private static final Duration ROOM_LIFETIME = Duration.ofHours(4);
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();
    private final Map<String, Room> rooms = new HashMap<>();

    public LiveQuizService() { this(Clock.systemUTC()); }
    LiveQuizService(Clock clock) { this.clock = clock; }

    public enum Phase { LOBBY, QUESTION, REVEAL, FINISHED }
    public record QuestionInput(String prompt, List<String> options, Integer correctIndex, Integer seconds) {}
    public record CreateGame(String title, List<QuestionInput> questions) {}
    public record JoinGame(String nickname) {}
    public record Answer(Integer round, Integer option) {}
    public record Advance(Integer round, Phase phase) {}
    public record Access(String code, String token, String role) {}
    public record Standing(String nickname, Integer score) {}
    public record View(String code, String title, String role, Phase phase, int round, int questionCount,
                       String question, List<String> options, Integer correctIndex, long remainingMs,
                       int durationSeconds, int playerCount, int answerCount, Integer selectedOption,
                       Integer yourScore, List<Standing> players) {}
    private record Question(String prompt, List<String> options, int correctIndex, int seconds) {}
    private static final class Player {
        final String nickname;
        int score;
        Player(String nickname) { this.nickname = nickname; }
    }
    private static final class Room {
        final String code, hostToken, title;
        final List<Question> questions;
        final Instant expiresAt;
        final Map<String, Player> players = new LinkedHashMap<>();
        final Map<String, Integer> answers = new HashMap<>();
        Phase phase = Phase.LOBBY;
        int round = -1;
        Instant deadline;
        Room(String code, String title, List<Question> questions, Instant expiresAt) {
            this.code = code; this.title = title; this.questions = questions; this.expiresAt = expiresAt;
            this.hostToken = UUID.randomUUID().toString();
        }
    }

    public synchronized Access create(CreateGame request) {
        cleanup();
        if (request == null || request.questions() == null || request.questions().isEmpty()
                || request.questions().size() > MAX_QUESTIONS)
            throw error(HttpStatus.BAD_REQUEST, "Provide 1 to 30 questions.");
        String title = clean(request.title(), 80, "Quiz title");
        List<Question> questions = request.questions().stream().map(this::validate).toList();
        if (rooms.size() >= MAX_ROOMS) throw error(HttpStatus.SERVICE_UNAVAILABLE, "Too many live rooms. Try again later.");
        String code;
        do { code = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000)); } while (rooms.containsKey(code));
        Room room = new Room(code, title, questions, clock.instant().plus(ROOM_LIFETIME));
        rooms.put(code, room);
        return new Access(code, room.hostToken, "host");
    }

    public synchronized Access join(String code, JoinGame request) {
        Room room = room(code);
        if (room.phase != Phase.LOBBY) throw error(HttpStatus.CONFLICT, "This quiz has already started.");
        if (room.players.size() >= MAX_PLAYERS) throw error(HttpStatus.CONFLICT, "The room is full.");
        String nickname = clean(request == null ? null : request.nickname(), 24, "Nickname");
        if (room.players.values().stream().anyMatch(p -> p.nickname.equalsIgnoreCase(nickname)))
            throw error(HttpStatus.CONFLICT, "Choose a different nickname.");
        String token = UUID.randomUUID().toString();
        room.players.put(token, new Player(nickname));
        return new Access(code, token, "player");
    }

    public synchronized View view(String code, String token) {
        Room room = room(code);
        boolean host = room.hostToken.equals(token);
        Player player = room.players.get(token);
        if (!host && player == null) throw error(HttpStatus.FORBIDDEN, "Join the room first.");
        closeExpiredQuestion(room);
        boolean reveal = room.phase == Phase.REVEAL || room.phase == Phase.FINISHED;
        Question active = room.round < 0 ? null : room.questions.get(room.round);
        List<Standing> standings = room.players.values().stream()
            .map(p -> new Standing(p.nickname, reveal ? p.score : null))
            .sorted(reveal ? Comparator.comparing(Standing::score).reversed().thenComparing(Standing::nickname, String.CASE_INSENSITIVE_ORDER)
                           : Comparator.comparing(Standing::nickname, String.CASE_INSENSITIVE_ORDER))
            .toList();
        return new View(code, room.title, host ? "host" : "player", room.phase, room.round,
                room.questions.size(), active == null ? null : active.prompt,
                active == null ? List.of() : active.options, reveal && active != null ? active.correctIndex : null,
                room.phase == Phase.QUESTION ? remaining(room) : 0,
                active == null ? 0 : active.seconds, room.players.size(), room.answers.size(),
                player == null ? null : room.answers.get(token), reveal && player != null ? player.score : null, standings);
    }

    public synchronized View advance(String code, String token, Advance request) {
        Room room = room(code);
        if (!room.hostToken.equals(token)) throw error(HttpStatus.FORBIDDEN, "Only the host can advance the quiz.");
        closeExpiredQuestion(room);
        if (request == null || request.round() == null || request.phase() != room.phase || request.round() != room.round)
            throw error(HttpStatus.CONFLICT, "The game changed. Refresh and try again.");
        switch (room.phase) {
            case LOBBY -> {
                if (room.players.isEmpty()) throw error(HttpStatus.CONFLICT, "At least one player must join.");
                startQuestion(room);
            }
            case QUESTION -> room.phase = Phase.REVEAL;
            case REVEAL -> {
                if (room.round + 1 >= room.questions.size()) room.phase = Phase.FINISHED;
                else startQuestion(room);
            }
            case FINISHED -> throw error(HttpStatus.CONFLICT, "The game has finished.");
        }
        return view(code, token);
    }

    public synchronized View answer(String code, String token, Answer request) {
        Room room = room(code);
        Player player = room.players.get(token);
        if (player == null) throw error(HttpStatus.FORBIDDEN, "Only joined players can answer.");
        closeExpiredQuestion(room);
        if (room.phase != Phase.QUESTION || request == null || request.round() == null || request.round() != room.round)
            throw error(HttpStatus.CONFLICT, "This question is closed or has changed.");
        if (request.option() == null || request.option() < 0 || request.option() > 3)
            throw error(HttpStatus.BAD_REQUEST, "Choose one of the four answers.");
        if (room.answers.containsKey(token)) throw error(HttpStatus.CONFLICT, "Answer already submitted.");
        long remaining = remaining(room);
        if (remaining <= 0) {
            room.phase = Phase.REVEAL;
            throw error(HttpStatus.CONFLICT, "Time is up.");
        }
        room.answers.put(token, request.option());
        Question q = room.questions.get(room.round);
        if (request.option() == q.correctIndex) player.score += 500 + (int) (500L * remaining / (q.seconds * 1000L));
        if (room.answers.size() == room.players.size()) room.phase = Phase.REVEAL;
        return view(code, token);
    }

    private void startQuestion(Room room) {
        room.round++;
        room.answers.clear();
        room.phase = Phase.QUESTION;
        room.deadline = clock.instant().plusSeconds(room.questions.get(room.round).seconds);
    }
    private long remaining(Room room) { return Math.max(0, Duration.between(clock.instant(), room.deadline).toMillis()); }
    private void closeExpiredQuestion(Room room) {
        if (room.phase == Phase.QUESTION && remaining(room) == 0) room.phase = Phase.REVEAL;
    }
    private void cleanup() { rooms.values().removeIf(r -> !clock.instant().isBefore(r.expiresAt)); }
    private Room room(String code) {
        cleanup();
        Room room = rooms.get(code);
        if (room == null) throw error(HttpStatus.NOT_FOUND, "Room not found or expired.");
        return room;
    }
    private Question validate(QuestionInput q) {
        if (q == null || q.options() == null || q.options().size() != 4 || q.correctIndex() == null
                || q.correctIndex() < 0 || q.correctIndex() > 3 || q.seconds() == null || q.seconds() < 5 || q.seconds() > 120)
            throw error(HttpStatus.BAD_REQUEST, "Each question needs four choices, one correct answer and 5–120 seconds.");
        List<String> options = q.options().stream().map(s -> clean(s, 120, "Answer")).toList();
        if (new HashSet<>(options.stream().map(s -> s.toLowerCase(Locale.ROOT)).toList()).size() != 4)
            throw error(HttpStatus.BAD_REQUEST, "Answers must be distinct.");
        return new Question(clean(q.prompt(), 200, "Question"), options, q.correctIndex(), q.seconds());
    }
    private static String clean(String value, int limit, String field) {
        if (value == null || value.strip().isEmpty() || value.strip().length() > limit || value.chars().anyMatch(Character::isISOControl))
            throw error(HttpStatus.BAD_REQUEST, field + " is required (maximum " + limit + " characters).");
        return value.strip();
    }
    private static ResponseStatusException error(HttpStatus status, String message) { return new ResponseStatusException(status, message); }
}
