package game.play;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import game.engine.Balance;
import game.engine.Balance.Ranked;
import game.play.Verdict.Outcome;
import tools.jackson.databind.json.JsonMapper;

class RatingTest {

	private static Ranked rules;

	@BeforeAll
	static void load() throws Exception {
		rules = new JsonMapper().readValue(new ClassPathResource("balance.json").getContentAsByteArray(), Balance.class).ranked();
	}

	private static int change(int rating, int opponent, Outcome outcome, int played) {
		return Rating.change(rating, opponent, outcome, played, rules);
	}

	@Test
	void theFirstFiveMatchesMoveItFaster() {
		for (int played = 0; played < 5; played++) {
			assertThat(change(800, 800, Outcome.WIN, played)).isEqualTo(32);
			assertThat(change(800, 800, Outcome.LOSS, played)).isEqualTo(-24);
		}
		assertThat(change(800, 800, Outcome.WIN, 5)).isEqualTo(16);
		assertThat(change(800, 800, Outcome.LOSS, 5)).isEqualTo(-12);
	}

	@Test
	void aLossCostsLessThanAnEqualWinGives() {
		for (int played : new int[] { 0, 5 }) {
			assertThat(-change(800, 800, Outcome.LOSS, played)).isPositive().isLessThan(change(800, 800, Outcome.WIN, played));
		}
	}

	@Test
	void aStrongerOpponentGivesMoreAndCostsLess() {
		assertThat(change(800, 900, Outcome.WIN, 5)).isEqualTo(20).isGreaterThan(change(800, 700, Outcome.WIN, 5));
		assertThat(change(800, 900, Outcome.LOSS, 5)).isEqualTo(-9).isGreaterThan(change(800, 700, Outcome.LOSS, 5));
	}

	@Test
	void aDrawMovesTheTwoTowardsEachOther() {
		assertThat(change(800, 800, Outcome.DRAW, 5)).isZero();
		assertThat(change(800, 900, Outcome.DRAW, 5)).isPositive();
		assertThat(change(800, 700, Outcome.DRAW, 5)).isNegative();
	}

	@Test
	void aRatingNeverGoesBelowZero() {
		assertThat(change(10, 10, Outcome.LOSS, 0)).isEqualTo(-10);
	}
}
