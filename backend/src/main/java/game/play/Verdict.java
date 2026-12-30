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
		/** The scores were too close, so quick-fire decided. */
		QUICK,
		/** Quick-fire was level too. */
		QUICK_EVEN,
		/** The player submitted nothing in time. */
		TIME,
		/** The opponent submitted nothing in time. */
		THEIR_TIME,
		/** Neither did, and both lose. */
		BOTH_TIME,
		/** The player was gone from a live match for too long. */
		LEFT,
		/** The opponent was. */
		THEY_LEFT,
		/** Both were, since the same moment, and both lose. */
		BOTH_LEFT;

		/** Whether nothing was handed in while there was time. */
		boolean isLate() {
			return this == TIME || this == THEIR_TIME || this == BOTH_TIME;
		}

		/** Whether two designs were compared, so nobody was late or gone. */
		boolean isCompared() {
			return this == SCORE || this == COST || this == EVEN || this == QUICK || this == QUICK_EVEN;
		}
	}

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
