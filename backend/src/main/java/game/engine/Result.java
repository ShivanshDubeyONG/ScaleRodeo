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
	 * @param old answered by a replica that was too far behind
	 * @param failure whether a built-in failure is active
	 */
	public record Second(int second, double newRequests, double retries, double good, double late, double old,
			double failed, double delayMs, boolean failure, List<ComponentSecond> components) {
	}

	/**
	 * Received, errors and waiting are in the component's own unit of work: queries for a database, requests for most.
	 *
	 * @param capacity what it could handle this second, after slowdowns and time spent waiting on others
	 * @param load work in front of it divided by capacity, so over 1 is overloaded. For a queue, how full it is
	 * @param waiting work still in line when the second ended
	 * @param hitShare share of what a cache or CDN was asked for that it had, null for other components and when not asked
	 * @param behindSeconds how long a replica needs to catch up with its database, null for other components
	 */
	public record ComponentSecond(String id, String type, double received, double capacity, double load, double delayMs,
			double errors, double waiting, Double hitShare, Double behindSeconds, State state) {
	}

	public enum State {
		IDLE, BUSY, STRUGGLING, DOWN
	}
}
