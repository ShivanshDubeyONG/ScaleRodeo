package game.play;

/** Who won a match, and what decided it. Always from the player's side. */
record Verdict(Outcome outcome, Reason reason) {

	enum Outcome {
		WIN, LOSS, DRAW
	}

	enum Reason {
		/** The better score. */
		SCORE,
		/** The scores were too close, so the cheaper design won. */
		COST,
		/** Close scores for the same money. */
		EVEN,
		/** The player submitted nothing in time. */
		TIME
	}

	static final Verdict TOO_LATE = new Verdict(Outcome.LOSS, Reason.TIME);

	/** @param tieWithin points between the scores up to which the cheaper design wins */
	static Verdict of(int score, int cost, int theirScore, int theirCost, int tieWithin) {
		if (Math.abs(score - theirScore) > tieWithin) {
			return new Verdict(score > theirScore ? Outcome.WIN : Outcome.LOSS, Reason.SCORE);
		}
		if (cost != theirCost) {
			return new Verdict(cost < theirCost ? Outcome.WIN : Outcome.LOSS, Reason.COST);
		}
		return new Verdict(Outcome.DRAW, Reason.EVEN);
	}
}
