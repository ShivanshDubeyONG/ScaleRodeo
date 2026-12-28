package game.play;

import game.engine.Balance.Arena;
import game.engine.Balance.Ranked;
import game.play.Verdict.Outcome;

/** Elo. Only the server works it out, and only when a Ranked match ends. */
final class Rating {

	private Rating() {
	}

	/**
	 * What a match does to a rating. Beating someone stronger gives more, and losing to someone stronger costs less.
	 *
	 * @param arena where the match was played
	 * @param played Ranked matches this player finished before
	 */
	static int change(int rating, int opponent, Outcome outcome, int played, Arena arena, Ranked rules) {
		double expected = 1 / (1 + StrictMath.pow(10, (opponent - rating) / 400.0));
		double most = played < rules.fastMatches() ? rules.fastMost() : rules.most();
		double change = most * switch (outcome) {
			case WIN -> 1 - expected;
			case DRAW -> 0.5 - expected;
			case LOSS -> -expected * arena.lossShare();
		};
		return Math.max((int) StrictMath.round(change), -rating);
	}
}
