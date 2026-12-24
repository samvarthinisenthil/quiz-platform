package com.quiz.live;

import java.time.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static com.quiz.live.LiveQuizService.*;
import static org.assertj.core.api.Assertions.*;

class LiveQuizServiceTest {
    private static final class MutableClock extends Clock {
        Instant time = Instant.parse("2026-01-01T00:00:00Z");
        public ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return this; }
        public Instant instant() { return time; }
        void advanceSeconds(int seconds) { time = time.plusSeconds(seconds); }
    }
    private final MutableClock clock = new MutableClock();
    private final LiveQuizService service = new LiveQuizService(clock);
    private CreateGame quiz() {
        return new CreateGame("Fixture quiz", List.of(new QuestionInput("First?", List.of("a","b","c","d"), 0, 10),new QuestionInput("Second?",List.of("one","two","three","four"),2,10)));
    }
    @Test void twoPlayersPlayCompleteGameWithScoringAndReveal() {
        Access host = service.create(quiz());
        Access p1 = service.join(host.code(), new JoinGame("Ada"));
        Access p2 = service.join(host.code(), new JoinGame("Lin"));
        assertThat(host.code()).matches("[0-9]{6}");
        assertThat(service.view(host.code(), p1.token()).playerCount()).isEqualTo(2);
        View started = service.advance(host.code(), host.token(), new Advance(-1,Phase.LOBBY));
        assertThat(started.phase()).isEqualTo(Phase.QUESTION);
        assertThat(started.correctIndex()).isNull();
        assertThat(started.players()).allMatch(p -> p.score()==null);
        clock.advanceSeconds(2);
        View first = service.answer(host.code(), p1.token(), new Answer(0,0));
        assertThat(first.correctIndex()).isNull();
        assertThat(first.yourScore()).isNull();
        assertThat(first.selectedOption()).isEqualTo(0);
        assertThatThrownBy(() -> service.answer(host.code(),p1.token(),new Answer(0,0))).isInstanceOf(ResponseStatusException.class);
        View reveal = service.answer(host.code(),p2.token(),new Answer(0,1));
        assertThat(reveal.phase()).isEqualTo(Phase.REVEAL);
        assertThat(reveal.correctIndex()).isEqualTo(0);
        assertThat(reveal.players()).containsExactly(new Standing("Ada",900),new Standing("Lin",0));
        service.advance(host.code(),host.token(),new Advance(0,Phase.REVEAL));
        assertThat(service.view(host.code(),p1.token()).selectedOption()).isNull();
        assertThatThrownBy(() -> service.answer(host.code(),p1.token(),new Answer(0,2))).isInstanceOf(ResponseStatusException.class);
        service.answer(host.code(),p1.token(),new Answer(1,2));
        service.answer(host.code(),p2.token(),new Answer(1,2));
        View finished=service.advance(host.code(),host.token(),new Advance(1,Phase.REVEAL));
        assertThat(finished.phase()).isEqualTo(Phase.FINISHED);
        assertThat(finished.players()).containsExactly(new Standing("Ada",1900),new Standing("Lin",1000));
    }
    @Test void serverDeadlinePreventsLateAnswer() {
        Access host=service.create(quiz()); Access p=service.join(host.code(),new JoinGame("Ada"));
        service.advance(host.code(),host.token(),new Advance(-1,Phase.LOBBY));
        clock.advanceSeconds(10);
        assertThatThrownBy(()->service.answer(host.code(),p.token(),new Answer(0,0))).isInstanceOf(ResponseStatusException.class);
        View v=service.view(host.code(),p.token());assertThat(v.phase()).isEqualTo(Phase.REVEAL);assertThat(v.yourScore()).isZero();
    }
    @Test void enforcesRoomMembershipHostAuthorityAndStaleTransitions() {
        Access host=service.create(quiz());
        assertThatThrownBy(()->service.advance(host.code(),host.token(),new Advance(-1,Phase.LOBBY))).isInstanceOf(ResponseStatusException.class);
        Access p=service.join(host.code(),new JoinGame("Ada"));
        assertThatThrownBy(()->service.join(host.code(),new JoinGame("ADA"))).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(()->service.view(host.code(),"unknown")).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(()->service.advance(host.code(),p.token(),new Advance(-1,Phase.LOBBY))).isInstanceOf(ResponseStatusException.class);
        service.advance(host.code(),host.token(),new Advance(-1,Phase.LOBBY));
        assertThatThrownBy(()->service.advance(host.code(),host.token(),new Advance(-1,Phase.LOBBY))).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(()->service.answer(host.code(),host.token(),new Answer(0,0))).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(()->service.join(host.code(),new JoinGame("Lin"))).isInstanceOf(ResponseStatusException.class);
        clock.advanceSeconds(4*3600);
        assertThatThrownBy(()->service.view(host.code(),p.token())).isInstanceOf(ResponseStatusException.class);
    }
    @Test void validatesQuestionShapeAndRejectsDuplicateOptions() {
        assertThatThrownBy(()->service.create(new CreateGame("empty",List.of()))).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(()->service.create(new CreateGame("bad",List.of(new QuestionInput("Q",List.of("a","A","b","c"),0,20))))).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(()->service.create(new CreateGame("bad",List.of(new QuestionInput("Q",List.of("a","b","c","d"),4,20))))).isInstanceOf(ResponseStatusException.class);
    }
}
