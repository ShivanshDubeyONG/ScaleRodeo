package game.engine;

import java.util.List;
import java.util.Map;

/**
 * What a design is tested against.
 *
 * @param trafficVariation how much traffic moves around its average each second, 0.05 for 5% either way
 * @param popular which part of a kind of traffic asks for the same things again, for kinds where any does
 * @param queriesPerRead database queries behind one read
 * @param distanceMs extra delay for a file fetched from the servers instead of from a CDN near the user
 * @param maxLagSeconds how far behind a replica may be before its answers are out of date
 * @param limits most of a component type this problem allows, for types it limits
 * @param target share of good requests that earns full goal points
 */
public record Problem(int seconds, List<Flow> flows, double trafficVariation, Map<Kind, Popular> popular,
		double queriesPerRead, double distanceMs, double maxLagSeconds, List<Failure> failures, double delayLimitMs,
		double target, int budget, int goodCost, List<String> offered, Map<String, Integer> limits) {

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

	/** Steady traffic from second {@code from} up to, not including, second {@code to}. */
	public record Flow(Kind kind, double perSecond, int from, int to) {
	}

	/**
	 * @param share share of requests that ask for one of the popular items. The rest ask for something different each time
	 * @param items how many popular items there are, all equally likely
	 */
	public record Popular(double share, int items) {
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
