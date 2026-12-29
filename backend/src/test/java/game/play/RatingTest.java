package game.play;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import game.engine.Balance;
import game.engine.Balance.Arena;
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
		return Rating.change(rating, opponent, outcome, played, rules.arena(1), rules);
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
	void anArenaOpensOnItsLine() {
		assertThat(arenaAt(1, 899)).isEqualTo(1);
		assertThat(arenaAt(1, 900)).isEqualTo(2);
		assertThat(arenaAt(2, 1049)).isEqualTo(2);
		assertThat(arenaAt(2, 1050)).isEqualTo(3);
		assertThat(arenaAt(1, 1050)).as("a long way in one go").isEqualTo(3);
		assertThat(arenaAt(3, 1199)).isEqualTo(3);
		assertThat(arenaAt(3, 1200)).isEqualTo(4);
		assertThat(arenaAt(4, 1349)).isEqualTo(4);
		assertThat(arenaAt(4, 1350)).isEqualTo(5);
		assertThat(arenaAt(5, 1549)).isEqualTo(5);
		assertThat(arenaAt(5, 1550)).isEqualTo(6);
		assertThat(arenaAt(6, 1749)).isEqualTo(6);
		assertThat(arenaAt(6, 1750)).isEqualTo(7);
		assertThat(arenaAt(7, 3000)).as("there is none above it").isEqualTo(7);
	}

	@Test
	void anArenaIsLeftFiftyPointsBelowItsLine() {
		assertThat(arenaAt(2, 899)).isEqualTo(2);
		assertThat(arenaAt(2, 851)).isEqualTo(2);
		assertThat(arenaAt(2, 850)).isEqualTo(1);
		assertThat(arenaAt(3, 1049)).isEqualTo(3);
		assertThat(arenaAt(3, 1001)).isEqualTo(3);
		assertThat(arenaAt(3, 1000)).isEqualTo(2);
		for (int[] line : new int[][] { { 4, 1200 }, { 5, 1350 }, { 6, 1550 }, { 7, 1750 } }) {
			assertThat(arenaAt(line[0], line[1] - 49)).isEqualTo(line[0]);
			assertThat(arenaAt(line[0], line[1] - 50)).isEqualTo(line[0] - 1);
		}
		assertThat(arenaAt(3, 850)).as("a long way in one go").isEqualTo(1);
		assertThat(arenaAt(1, 0)).as("there is none below it").isEqualTo(1);
	}

	@Test
	void whoeverDropsHasToReachTheLineAgain() {
		int arena = arenaAt(2, 850);
		assertThat(arenaAt(arena, 899)).isEqualTo(1);
		assertThat(arenaAt(arena, 900)).isEqualTo(2);
	}

	private static int arenaAt(int number, int rating) {
		return rules.arenaAt(number, rating).number();
	}

	@Test
	void theArenasHaveTheirLinesAndTimes() {
		assertThat(rules.arenas()).extracting(Arena::number).containsExactly(1, 2, 3, 4, 5, 6, 7);
		assertThat(rules.arenas()).extracting(Arena::fromRating).containsExactly(0, 900, 1050, 1200, 1350, 1550, 1750);
		assertThat(rules.arenas()).extracting(Arena::buildSeconds).containsExactly(180, 300, 420, 480, 600, 900, 1200);
		assertThat(rules.arenas()).extracting(Arena::picks).containsExactly(0, 0, 4, 4, 4, 4, 4);
		assertThat(rules.arenas()).extracting(Arena::tests).containsExactly(2, 2, 2, 3, 3, 3, 3);
		assertThat(rules.arenas()).extracting(Arena::attacks).containsExactly(0, 0, 0, 2, 2, 2, 2);
		assertThat(rules.arenas()).allMatch(arena -> arena.number() > 3 ? arena.lossShare() == 1 : arena.lossShare() < 1);
	}

	@Test
	void aRatingNeverGoesBelowZero() {
		assertThat(change(10, 10, Outcome.LOSS, 0)).isEqualTo(-10);
	}
}
