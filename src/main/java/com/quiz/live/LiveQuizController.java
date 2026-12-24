package com.quiz.live;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;
import static com.quiz.live.LiveQuizService.*;

@RestController
@RequestMapping("/api/live/rooms")
public class LiveQuizController {
    private final LiveQuizService games;
    public LiveQuizController(LiveQuizService games) { this.games = games; }

    @PostMapping
    public ResponseEntity<Access> create(@RequestBody CreateGame request) {
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore()).body(games.create(request));
    }
    @PostMapping("/{code}/join")
    public ResponseEntity<Access> join(@PathVariable String code, @RequestBody JoinGame request) {
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore()).body(games.join(code, request));
    }
    @GetMapping("/{code}")
    public ResponseEntity<View> view(@PathVariable String code, @RequestHeader("X-Quiz-Token") String token) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(games.view(code, token));
    }
    @PostMapping("/{code}/advance")
    public ResponseEntity<View> advance(@PathVariable String code, @RequestHeader("X-Quiz-Token") String token, @RequestBody Advance request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(games.advance(code, token, request));
    }
    @PostMapping("/{code}/answer")
    public ResponseEntity<View> answer(@PathVariable String code, @RequestHeader("X-Quiz-Token") String token, @RequestBody Answer request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(games.answer(code, token, request));
    }
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> invalid(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).cacheControl(CacheControl.noStore()).body(Map.of("message", e.getReason()));
    }
}
