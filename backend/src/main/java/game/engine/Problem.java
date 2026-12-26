package game.engine;

import java.util.List;
import java.util.Map;

/**
 * What a design is tested against.
 *
 * @param trafficVariation how much traffic moves around its average each second, 0.05 for 5% either way
 * @param limits most of a component type this problem allows, for types it limits
 * @param target share of good requests that earns full goal points
 */
public record Problem(int seconds, List<Flow> flows, double trafficVariation, List<Failure> failures,
		double delayLimitMs, double target, int budget, int goodCost, List<String> offered,
		Map<String, Integer> limits) {

	public enum Kind {
		READ, WRITE
	}

	/** Steady traffic from second {@code from} up to, not including, second {@code to}. */
	public record Flow(Kind kind, double perSecond, int from, int to) {
	}

	public enum Effect {
		KILL, SLOW
	}

	/**
	 * Hits one component of the given type. The seed picks which one.
	 *
	 * @param slowBy for SLOW: multiplies delay and divides capacity
	 */
	public record Failure(Effect effect, String type, int from, int to, double slowBy) {
	}
}
