package game.problem;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import game.engine.Components;
import game.engine.Design;
import game.engine.Design.Node;
import game.engine.DesignCheck;
import game.engine.InvalidDesignException.Issue;
import game.engine.Problem;
import game.engine.Problem.Effect;
import game.engine.Problem.Failure;
import game.engine.Problem.Flow;
import game.engine.Problem.Kind;
import game.engine.Problem.Popular;
import game.engine.Role;

/**
 * The rules of Simulation mode. The player sets the traffic and decides what goes wrong, and there is no budget.
 *
 * @param limits most of each component type. Every type has one, so together they cap the size of a design
 * @param spikeTimes how many times the usual traffic arrives during a spike
 * @param slowBy how much slower a slowed database is
 * @param lastsSeconds how long a spike or a slow database lasts. A killed component stays down
 */
public record Sandbox(int seconds, double trafficVariation, long seed, Map<Kind, Amount> traffic,
		Map<Kind, Popular> popular, double queriesPerRead, double queriesPerWrite, double distanceMs, double maxLagSeconds,
		int maxWaitSeconds, int fairWithinSeconds, double delayLimitMs, double target, List<String> offered, Map<String, Integer> limits, double spikeTimes, double slowBy,
		int lastsSeconds) {

	/** Requests per second, to begin with and at most. */
	public record Amount(int start, int most) {
	}

	public enum Action {
		KILL, SLOW, SPIKE
	}

	/**
	 * Something the player did during a replay.
	 *
	 * @param second counted from 0, like the timeline
	 * @param node the component it was done to, null for a spike
	 */
	public record Event(Action action, int second, String node) {
	}

	/** Why this cannot run, or nothing if it can. */
	public List<Issue> check(Design design, Map<Kind, Double> perSecond, List<Event> events, Components components) {
		List<Issue> issues = new ArrayList<>(checkTraffic(perSecond));
		if (issues.isEmpty() && design != null && design.nodes() != null && design.links() != null) {
			// Before the graph is looked at, because that takes longer the bigger it is.
			int most = limits.values().stream().mapToInt(Integer::intValue).sum();
			if (design.nodes().size() > most || design.links().size() > most * most) {
				issues.add(new Issue("too_big", "This design is too big. At most " + most + " components fit."));
			}
		}
		if (issues.isEmpty()) {
			issues.addAll(DesignCheck.all(design, problem(design, perSecond, List.of()), components));
		}
		if (issues.isEmpty()) {
			checkEvents(design, events, components).ifPresent(issues::add);
		}
		return issues;
	}

	/** Only for what {@link #check} accepts. */
	public Problem problem(Design design, Map<Kind, Double> perSecond, List<Event> events) {
		List<Flow> flows = new ArrayList<>();
		List<Failure> failures = new ArrayList<>();
		perSecond.forEach((kind, amount) -> {
			if (amount > 0) {
				flows.add(new Flow(kind, amount, 0, seconds));
			}
		});
		List<Flow> usual = List.copyOf(flows);
		for (Event event : events) {
			int from = event.second();
			switch (event.action()) {
				case SPIKE -> usual
					.forEach(flow -> flows.add(new Flow(flow.kind(), flow.perSecond() * (spikeTimes - 1), from, end(event))));
				case KILL -> failures.add(new Failure(Effect.KILL, type(design, event.node()), from, end(event), 1, event.node()));
				case SLOW ->
					failures.add(new Failure(Effect.SLOW, type(design, event.node()), from, end(event), slowBy, event.node()));
			}
		}
		return new Problem(seconds, flows, trafficVariation, popular, queriesPerRead, queriesPerWrite, distanceMs,
				maxLagSeconds, maxWaitSeconds, fairWithinSeconds, failures, delayLimitMs, target, Integer.MAX_VALUE, 0, offered, limits, null, false);
	}

	private List<Issue> checkTraffic(Map<Kind, Double> perSecond) {
		if (perSecond == null || perSecond.values().stream().anyMatch(amount -> amount == null)) {
			return List.of(new Issue("bad_traffic", "Say how much traffic arrives each second."));
		}
		List<Issue> issues = new ArrayList<>();
		perSecond.forEach((kind, amount) -> {
			int most = traffic.get(kind).most();
			if (!(amount >= 0 && amount <= most)) {
				issues.add(new Issue("bad_traffic",
						String.format(Locale.ENGLISH, "Set %s from 0 to %,d a second.", kind.plural(), most)));
			}
		});
		if (issues.isEmpty() && perSecond.values().stream().allMatch(amount -> amount == 0)) {
			issues.add(new Issue("no_traffic", "Set some traffic first."));
		}
		return issues;
	}

	/** Stops at the first event that makes no sense. */
	private Optional<Issue> checkEvents(Design design, List<Event> events, Components components) {
		if (events == null || events.stream().anyMatch(event -> event == null || event.action() == null)) {
			return Optional.of(new Issue("bad_event", "Say what happens, and when."));
		}
		List<Event> before = new ArrayList<>();
		for (Event event : events.stream().sorted(Comparator.comparingInt(Event::second)).toList()) {
			String problem = whyNot(event, before, design, components);
			if (problem != null) {
				return Optional.of(new Issue("bad_event", problem));
			}
			before.add(event);
		}
		return Optional.empty();
	}

	private String whyNot(Event event, List<Event> before, Design design, Components components) {
		if (event.second() < 0 || event.second() >= seconds) {
			return "Pick a second from 1 to " + seconds + ".";
		}
		String when = " at second " + (event.second() + 1) + ".";
		if (event.action() == Action.SPIKE) {
			if (event.node() != null) {
				return "A traffic spike hits the whole system, not one component.";
			}
			return lasts(before, event, Action.SPIKE) ? "Traffic is already spiking" + when : null;
		}
		String type = type(design, event.node());
		if (type == null) {
			return "Pick a component that is on the board.";
		}
		if (event.action() == Action.SLOW && components.find(type).role() != Role.DATABASE) {
			return "Only a database can be slowed. Pick the database.";
		}
		if (lasts(before, event, Action.KILL)) {
			return event.node() + " is already down" + when;
		}
		return event.action() == Action.SLOW && lasts(before, event, Action.SLOW) ? event.node() + " is already slow" + when
				: null;
	}

	/** Whether the same thing was done to the same component before, and is still going on. */
	private boolean lasts(List<Event> before, Event now, Action action) {
		return before.stream()
			.anyMatch(event -> event.action() == action && now.second() < end(event)
					&& (event.node() == null || event.node().equals(now.node())));
	}

	private int end(Event event) {
		return event.action() == Action.KILL ? seconds : Math.min(seconds, event.second() + lastsSeconds);
	}

	private static String type(Design design, String id) {
		return design.nodes().stream().filter(node -> node.id().equals(id)).map(Node::type).findFirst().orElse(null);
	}
}
