package game.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.List;

import org.junit.jupiter.api.Test;

import game.engine.Problem.Effect;
import game.engine.Problem.Failure;
import game.engine.Problem.Kind;
import game.engine.Result.Second;
import game.engine.Station.Parcel;

/** The delay limit is 300 ms, the target 99%, the budget 300 and the good cost 200. */
class ScoreTest {

	private final Score score = new Score(Fixtures.steady(100), Fixtures.BALANCE);

	private Second add(Score score, int second, double amount, double delayMs, double failed) {
		return score.record(second, 0, 0, List.of(new Parcel(Kind.READ, amount, delayMs)), List.of(), List.of(), failed, List.of());
	}

	@Test
	void p99IsTheDelayThat99PercentOfAnsweredRequestsStayWithin() {
		// 985 fast, 10 slower and 5 very slow: request number 990 of 1000 is one of the slower ones.
		List<Second> timeline = List.of(add(score, 0, 985, 20, 0), add(score, 1, 10, 200, 0), add(score, 2, 5, 2000, 0));
		assertThat(score.result(200, timeline).overall().p99DelayMs()).isEqualTo(200);
	}

	@Test
	void p99LeavesOutFailedRequestsAndIsEmptyWhenNothingWasAnswered() {
		List<Second> timeline = List.of(add(score, 0, 10, 20, 90));
		assertThat(score.result(200, timeline).overall().p99DelayMs()).isEqualTo(20);

		Score nothing = new Score(Fixtures.steady(100), Fixtures.BALANCE);
		Second dead = nothing.record(0, 0, 0, List.of(), List.of(), List.of(), 100, List.of());
		assertThat(nothing.result(200, List.of(dead)).overall().p99DelayMs()).isNull();
	}

	@Test
	void uptimeIsTheShareOfSecondsWith95PercentAnswered() {
		// Late answers still count as up. 94 of 100 does not.
		List<Second> timeline = List.of(add(score, 0, 100, 20, 0), add(score, 1, 100, 900, 0), add(score, 2, 95, 20, 5),
				add(score, 3, 94, 20, 6));
		assertThat(score.result(200, timeline).overall().uptime()).isEqualTo(0.75);
	}

	@Test
	void withoutAFailureWindowTheFailurePointsFollowTheOverallShare() {
		Result result = score.result(200, List.of(add(score, 0, 80, 20, 20)));
		assertThat(result.overall().failureGoodShare()).isNull();
		assertThat(result.score().failurePoints()).isEqualTo(16, within(0.001));
		// 60 * (0.80 - 0.50) / (0.99 - 0.50)
		assertThat(result.score().goalPoints()).isEqualTo(36.735, within(0.001));
		assertThat(result.score().costPoints()).isEqualTo(16, within(0.001));
		assertThat(result.score().total()).isEqualTo(69);
		assertThat(result.score().stars()).isEqualTo(1);
	}

	@Test
	void failurePeriodsCountForFailurePointsOnly() {
		Score withFailure = new Score(Fixtures.steady(100, new Failure(Effect.KILL, "app-server", 1, 2, 1)),
				Fixtures.BALANCE);
		Result result = withFailure.result(250,
				List.of(add(withFailure, 0, 100, 20, 0), add(withFailure, 1, 25, 20, 75)));
		assertThat(result.overall().goodShare()).isEqualTo(1);
		assertThat(result.overall().failureGoodShare()).isEqualTo(0.25);
		assertThat(result.score().goalPoints()).isEqualTo(60);
		assertThat(result.score().costPoints()).isEqualTo(10);
		assertThat(result.score().failurePoints()).isEqualTo(5);
		assertThat(result.score().total()).isEqualTo(75);
		assertThat(result.score().stars()).isEqualTo(2);
	}

	@Test
	void aCheapDesignThatDoesNothingEarnsNothing() {
		Result result = score.result(0, List.of(score.record(0, 0, 0, List.of(), List.of(), List.of(), 100, List.of())));
		assertThat(result.score().total()).isZero();
	}

	@Test
	void lateRequestsAreAnsweredButNotGood() {
		assertThat(add(score, 0, 10, 300, 0).good()).isEqualTo(10);
		assertThat(add(score, 1, 10, 300.1, 0).late()).isEqualTo(10);
	}
}
