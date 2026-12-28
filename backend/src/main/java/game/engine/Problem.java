package game.engine;

import java.util.List;
import java.util.Map;

/**
 * What a design is tested against.
 *
 * @param trafficVariation how much traffic moves around its average each second, 0.05 for 5% either way
 * @param popular which part of a kind of traffic asks for the same things again, for kinds where any does
 * @param queriesPerRead database queries behind one read
 * @param queriesPerWrite database queries behind one write
 * @param distanceMs extra delay for a file fetched from the servers instead of from a CDN near the user
 * @param maxLagSeconds how far behind a replica may be before its answers are out of date
 * @param maxWaitSeconds how long a task may wait in a queue, or a write in a checkout queue, before it is lost. A task then
 * counts when a worker starts it. 0 for no limit: a task counts as soon as the queue has it
 * @param fairWithinSeconds how much later than someone still waiting a write may have come and still be let in first. More
 * is out of turn, and does not count as good. 0 if the order does not matter
 * @param limits most of a component type this problem allows, for types it limits
 * @param move records that change databases while the test runs, null if none do
 * @param uniqueIds whether every write makes a record that needs an id no other record has, in any database
 * @param target share of good requests that earns full goal points
 */
public record Problem(int seconds, List<Flow> flows, double trafficVariation, Map<Kind, Popular> popular,
		double queriesPerRead, double queriesPerWrite, double distanceMs, double maxLagSeconds, int maxWaitSeconds,
		int fairWithinSeconds, List<Failure> failures, double delayLimitMs,
		double target, int budget, int goodCost, List<String> offered, Map<String, Integer> limits, Move move, boolean uniqueIds) {

	/** The same, with only these components to build with. */
	public Problem offering(List<String> types) {
		return new Problem(seconds, flows, trafficVariation, popular, queriesPerRead, queriesPerWrite, distanceMs, maxLagSeconds, maxWaitSeconds,
				fairWithinSeconds, failures, delayLimitMs, target, budget, goodCost, types, limits, move, uniqueIds);
	}

	/** STATIC is files such as videos and images. TASK is slow work nobody has to wait for, such as making a report. */
	public enum Kind {

		READ("reads"), WRITE("writes"), STATIC("files"), TASK("slow tasks");

		private final String plural;

		Kind(String plural) {
			this.plural = plural;
		}

		public String plural() {
			return plural;
		}
	}

	/**
	 * Steady traffic from second {@code from} up to, not including, second {@code to}.
	 *
	 * @param callers how many callers share it equally, which is all a rate limiter knows about them. Null for many
	 * ordinary users who each send very little
	 */
	public record Flow(Kind kind, double perSecond, int from, int to, Integer callers) {

		public Flow(Kind kind, double perSecond, int from, int to) {
			this(kind, perSecond, from, to, null);
		}
	}

	/**
	 * @param share share of requests that ask for one of the popular items. The rest ask for something different each time
	 * @param items how many popular items there are, all equally likely
	 * @param leavesEvery seconds between the moments they all leave the cache, because they changed. Null for never
	 */
	public record Popular(double share, int items, Integer leavesEvery) {

		public Popular(double share, int items) {
			this(share, items, null);
		}
	}

	/**
	 * What it takes to spread records over more databases. Each new one gets an equal share of them from those that have
	 * them now.
	 *
	 * @param from ids of the databases that have the records when the test starts
	 * @param records how many there are in total
	 * @param copyPerSecond records one new database can take in each second
	 * @param earlyAt second at which sharding that does not wait for the copy switches anyway
	 * @param pauseMs how long requests for moving records are held up in the second of the switch
	 */
	public record Move(List<String> from, double records, double copyPerSecond, int earlyAt, double pauseMs) {
	}

	public enum Effect {
		KILL, SLOW
	}

	/**
	 * Hits one component of the given type.
	 *
	 * @param node id of the component to hit, or null to let the seed pick one
	 * @param slowBy for SLOW: multiplies delay and divides capacity
	 */
	public record Failure(Effect effect, String type, int from, int to, double slowBy, String node) {

		public Failure(Effect effect, String type, int from, int to, double slowBy) {
			this(effect, type, from, to, slowBy, null);
		}
	}
}
