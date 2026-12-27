package game.engine;

import java.util.List;

import game.engine.Result.State;

/**
 * balance.json.
 *
 * @param goalFloor share of good requests that earns 0 goal points
 * @param stars scores needed for 1, 2 and 3 stars
 * @param busyAt load at which a component is busy
 * @param strugglingAt load at which a component is struggling
 * @param slowestAt load at which delay stops climbing, and only waiting adds to it
 * @param timeoutMs how long a request waits in line before it fails
 * @param retryShare share of failed requests that come back in the next second
 * @param upShare share of requests that must be answered for a second to count as up
 * @param review limits for match review
 * @param progress what Solo stars are worth. The engine does not use it
 * @param casual rules of a Casual match. The engine does not use them
 */
public record Balance(int goalPoints, int costPoints, int failurePoints, double goalFloor, List<Integer> stars,
		double busyAt, double strugglingAt, double slowestAt, double timeoutMs, double retryShare, double upShare,
		Review review, Progress progress, Casual casual) {

	/**
	 * @param bigChange score change that makes a component great or a blunder, instead of good or a mistake
	 * @param steps most changes tried one after another to find a stronger design
	 * @param heldUpBelow share of its normal capacity below which a server is waiting for something
	 * @param slowAnswerMs delay from which something else is slow enough to hold a server up
	 */
	public record Review(int bigChange, int steps, double heldUpBelow, double slowAnswerMs) {
	}

	/**
	 * @param xpPerStar XP for each star of a level's best result
	 * @param xpPerLevel XP between two player levels
	 */
	public record Progress(int xpPerStar, int xpPerLevel, List<Badge> badges) {
	}

	/**
	 * @param stars stars needed
	 * @param levels numbers of the Solo levels that all need them. Empty means any one level will do
	 * @param casualWins Casual matches to win instead. Null for a badge from Solo
	 */
	public record Badge(String id, int stars, List<Integer> levels, Integer casualWins) {
	}

	/**
	 * @param tests practice tests for each match
	 * @param tieWithin points between two scores up to which the cheaper design wins
	 * @param startSkill hidden skill of a new player, between 0 and {@code mostSkill}
	 * @param skillStep how much a win adds and a loss takes away
	 * @param worthwhile points a bot has to gain in practice before an idea counts as clearly helping
	 * @param bots weakest first
	 * @param doneFrom earliest share of the building time after which a bot says it is done
	 * @param doneTo latest share
	 * @param testingSeconds how long a bot says it is testing, each time
	 */
	public record Casual(int readSeconds, int buildSeconds, int tests, int tieWithin, int startSkill, int mostSkill,
			int skillStep, int worthwhile, List<BotLevel> bots, double doneFrom, double doneTo, int testingSeconds, List<String> names) {

		/** The strongest bot this skill has reached. */
		public BotLevel botFor(int skill) {
			return bots.stream().filter(bot -> skill >= bot.fromSkill()).reduce((weaker, stronger) -> stronger).orElseThrow();
		}
	}

	/**
	 * @param patience ideas it looks at before it stops waiting for one that clearly helps
	 * @param tries ideas it looks at after that one
	 */
	public record BotLevel(int fromSkill, int patience, int tries) {

		/** The most ideas it can look at. */
		public int most() {
			return patience + tries;
		}
	}

	State state(double load) {
		return load >= strugglingAt ? State.STRUGGLING : load >= busyAt ? State.BUSY : State.IDLE;
	}
}
