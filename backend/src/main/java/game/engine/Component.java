package game.engine;

import java.util.List;

/**
 * One entry of components.json.
 *
 * @param capacity requests per second
 * @param delayMs delay with no load
 * @param slots requests it can hold open while waiting on the next component, 0 for no limit
 * @param healthCheckSeconds how long it takes to notice that a component behind it died or came back
 * @param maxPerDesign 0 for no limit
 */
public record Component(String type, int cost, double capacity, double delayMs, int slots, int healthCheckSeconds,
		int maxPerDesign, List<String> connectsTo) {
}
