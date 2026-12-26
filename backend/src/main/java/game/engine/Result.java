package game.engine;

import java.util.List;

public record Result(Score score, Overall overall, List<Second> timeline) {

	public record Score(int total, int stars, double goalPoints, double costPoints, double failurePoints) {
	}

	/**
	 * @param goodShare share of good requests outside failure periods
	 * @param failureGoodShare share of good requests during failures, null if the run had none
	 * @param p99DelayMs 99% of answered requests were at least this fast, null if none were answered
	 * @param uptime share of seconds in which nearly all requests were answered
	 */
	public record Overall(boolean goalMet, double goodShare, Double failureGoodShare, Double p99DelayMs, double uptime,
			int cost) {
	}

	/**
	 * @param newRequests sent by users this second
	 * @param retries sent again because they failed the second before
	 * @param good answered within the delay limit
	 * @param late answered, but over the delay limit
	 * @param failure whether a built-in failure is active
	 */
	public record Second(int second, double newRequests, double retries, double good, double late, double failed,
			double delayMs, boolean failure, List<ComponentSecond> components) {
	}

	/**
	 * @param capacity what it could handle this second, after slowdowns and time spent waiting on others
	 * @param load work in front of it divided by capacity, so over 1 is overloaded
	 * @param waiting requests still in line when the second ended
	 */
	public record ComponentSecond(String id, String type, double received, double capacity, double load, double delayMs,
			double errors, double waiting, State state) {
	}

	public enum State {
		IDLE, BUSY, STRUGGLING, DOWN
	}
}
