package game.play;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import game.play.Verdict.Outcome;
import game.play.Verdict.Reason;

class VerdictTest {

	private static Verdict of(int score, int cost, int theirScore, int theirCost) {
		return Verdict.of(score, cost, theirScore, theirCost, 2);
	}

	@Test
	void threePointsDecideWhateverTheCost() {
		assertThat(of(83, 500, 80, 100)).isEqualTo(new Verdict(Outcome.WIN, Reason.SCORE));
		assertThat(of(80, 100, 83, 500)).isEqualTo(new Verdict(Outcome.LOSS, Reason.SCORE));
	}

	@Test
	void withinTwoPointsTheCheaperDesignWins() {
		assertThat(of(80, 290, 82, 300)).isEqualTo(new Verdict(Outcome.WIN, Reason.COST));
		assertThat(of(82, 300, 80, 290)).isEqualTo(new Verdict(Outcome.LOSS, Reason.COST));
		assertThat(of(80, 300, 80, 290)).isEqualTo(new Verdict(Outcome.LOSS, Reason.COST));
	}

	@Test
	void withinTwoPointsForTheSameMoneyIsADraw() {
		assertThat(of(80, 300, 82, 300)).isEqualTo(new Verdict(Outcome.DRAW, Reason.EVEN));
		assertThat(of(82, 300, 80, 300)).isEqualTo(new Verdict(Outcome.DRAW, Reason.EVEN));
		assertThat(of(83, 300, 80, 300).outcome()).isEqualTo(Outcome.WIN);
	}
}
