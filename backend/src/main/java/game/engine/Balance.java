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
 */
public record Balance(int goalPoints, int costPoints, int failurePoints, double goalFloor, List<Integer> stars,
		double busyAt, double strugglingAt, double slowestAt, double timeoutMs, double retryShare, double upShare,
		Review review, Progress progress) {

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
	 */
	public record Badge(String id, int stars, List<Integer> levels) {
	}

	State state(double load) {
		return load >= strugglingAt ? State.STRUGGLING : load >= busyAt ? State.BUSY : State.IDLE;
	}
}
