package game.search;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import game.engine.Balance;
import game.engine.Components;
import game.engine.Problem;
import game.engine.Problem.Effect;
import game.engine.Result;
import game.engine.Result.ComponentSecond;
import game.engine.Result.Second;
import game.engine.Result.State;
import game.engine.Role;
import game.search.Review.Bottleneck;
import game.search.Review.Reason;

/** Finds who is to blame for the requests a run lost, second by second, from its timeline. */
final class Bottlenecks {

	/** Everything lost to one type of component. */
	private static final class Blame {

		private final TreeSet<String> components = new TreeSet<>();

		private final Map<Reason, Double> reasons = new EnumMap<>(Reason.class);

		private final double[] lost;

		private Blame(int seconds) {
			lost = new double[seconds];
		}

		private double total() {
			double total = 0;
			for (double second : lost) {
				total += second;
			}
			return total;
		}
	}

	/** Stands in for a component type when no component is to blame. */
	private static final String NONE = "";

	/** Who a server waits for. */
	private static final Set<Role> ASKED = EnumSet.of(Role.CACHE, Role.REPLICA, Role.DATABASE, Role.STANDBY, Role.FILES, Role.SEARCH_INDEX, Role.GEO_INDEX,
			Role.FEED);

	private final Components components;

	private final Problem problem;

	private final Balance.Review limits;

	private final Map<String, Blame> blames = new LinkedHashMap<>();

	private Bottlenecks(Components components, Problem problem, Balance.Review limits) {
		this.components = components;
		this.problem = problem;
		this.limits = limits;
	}

	/** Null if nothing was lost. */
	static Bottleneck find(Result result, Components components, Problem problem, Balance.Review limits) {
		Bottlenecks search = new Bottlenecks(components, problem, limits);
		double all = 0;
		for (Second second : result.timeline()) {
			search.look(second);
			all += second.failed() + second.late() + second.old() + second.twice() + second.unfair();
		}
		return search.worst(result.timeline(), all);
	}

	private void look(Second now) {
		double errors = now.components().stream().mapToDouble(ComponentSecond::errors).sum();
		if (now.failed() > 0 && errors > 0) {
			for (ComponentSecond component : now.components()) {
				double waited = component.line() == null ? 0 : component.line().gaveUp();
				if (waited > 0) {
					add(component.type(), Reason.WAITED, List.of(component), now, now.failed() * waited / errors);
				}
				// A database counts its errors in queries.
				double taken = component.ids() == null ? 0 : component.ids().taken() * problem.queriesPerWrite();
				if (taken > 0) {
					add(component.type(), Reason.TAKEN, List.of(component), now, now.failed() * taken / errors);
				}
				double other = now.failed() * (component.errors() - waited - taken) / errors;
				if (other > 0 && isRegionGone(now) && role(component) != Role.REGION) {
					add(NONE, Reason.OUTAGE, List.of(), now, other);
				}
				else if (other > 0) {
					blame(culprit(component, now), now, other);
				}
			}
		}
		if (now.late() > 0) {
			ComponentSecond slowest = slowest(now.components());
			if (problem.distanceMs() > 0 && slowest.delayMs() <= problem.delayLimitMs()) {
				add(NONE, Reason.FAR, List.of(), now, now.late());
			}
			else {
				blame(culprit(slowest, now), now, now.late());
			}
		}
		if (now.twice() > 0) {
			List<ComponentSecond> forgot = now.components().stream().filter(c -> role(c) == Role.KEYS).toList();
			add(forgot.isEmpty() ? NONE : forgot.getFirst().type(), Reason.TWICE, forgot, now, now.twice());
		}
		if (now.unfair() > 0) {
			List<ComponentSecond> unfair = now.components()
				.stream()
				.filter(c -> c.line() != null && c.line().outOfTurn() > 0)
				.toList();
			add(unfair.getFirst().type(), Reason.UNFAIR, unfair, now, now.unfair());
		}
		if (now.old() > 0) {
			List<ComponentSecond> missing = now.components()
				.stream()
				.filter(c -> c.shard() != null && c.shard().inUse() && c.shard().copied() < 1)
				.toList();
			if (!missing.isEmpty()) {
				add(missing.getFirst().type(), Reason.MISSING, missing, now, now.old());
				return;
			}
			List<ComponentSecond> split = now.components().stream().filter(c -> c.apart() != null).toList();
			if (!split.isEmpty()) {
				add(split.getFirst().type(), Reason.SPLIT, split, now, now.old());
				return;
			}
			List<ComponentSecond> databases = now.components().stream().filter(c -> role(c) == Role.DATABASE).toList();
			if (databases.size() > 1 && databases.getFirst().shard() == null) {
				add(databases.getFirst().type(), Reason.ASTRAY, databases, now, now.old());
				return;
			}
			List<ComponentSecond> behind = now.components()
				.stream()
				.filter(c -> c.behindSeconds() != null && c.behindSeconds() > problem.maxLagSeconds())
				.toList();
			if (!behind.isEmpty()) {
				String type = behind.getFirst().type();
				add(type, Reason.BEHIND, behind.stream().filter(c -> c.type().equals(type)).toList(), now, now.old());
			}
		}
	}

	private boolean isRegionGone(Second now) {
		return problem.failures()
			.stream()
			.anyMatch(failure -> failure.effect() == Effect.OUTAGE && now.second() >= failure.from() && now.second() < failure.to());
	}

	/** Follows trouble to where it comes from: a component that fails requests may only be waiting for another one. */
	private ComponentSecond culprit(ComponentSecond component, Second now) {
		if (component.state() == State.DOWN) {
			String needed = problem.extras().needs().get(component.type());
			return now.components().stream().filter(c -> c.state() == State.DOWN && c.type().equals(needed)).findFirst().orElse(component);
		}
		if (role(component) == Role.SERVER
				&& component.capacity() < components.find(component.type()).capacity() * limits.heldUpBelow()) {
			List<ComponentSecond> asked = now.components()
				.stream()
				.filter(c -> ASKED.contains(role(c)))
				.toList();
			if (!asked.isEmpty() && slowest(asked).delayMs() > limits.slowAnswerMs()) {
				return slowest(asked);
			}
		}
		if (role(component) == Role.BREAKER) {
			// It turns requests away because of someone behind it.
			List<ComponentSecond> behind = now.components()
				.stream()
				.filter(c -> List.of(Role.REPLICA, Role.DATABASE, Role.STANDBY, Role.SHARDER).contains(role(c)))
				.toList();
			return behind.stream().filter(c -> c.state() == State.DOWN).findFirst().orElseGet(() -> slowest(behind));
		}
		if ((role(component) == Role.BALANCER || role(component) == Role.ROUTER) && component.load() <= 1) {
			// It only fails requests itself when it has no server left to send them to.
			return now.components()
				.stream()
				.filter(c -> c.state() == State.DOWN && (role(c) == Role.SERVER || role(c) == Role.BALANCER))
				.findFirst()
				.map(c -> culprit(c, now))
				.orElse(component);
		}
		return component;
	}

	private void blame(ComponentSecond culprit, Second now, double requests) {
		Reason reason = culprit.state() == State.DOWN ? Reason.DOWN
				: culprit.state() == State.STRUGGLING || culprit.waiting() > 0 ? Reason.OVERLOADED : Reason.SLOW;
		// Servers side by side are often equally slow. Then it is not only the first one.
		List<ComponentSecond> alike = now.components()
			.stream()
			.filter(c -> c.type().equals(culprit.type()) && c.state() == culprit.state() && c.delayMs() == culprit.delayMs())
			.toList();
		add(culprit.type(), reason, alike, now, requests);
	}

	private void add(String type, Reason reason, List<ComponentSecond> at, Second now, double requests) {
		Blame blame = blames.computeIfAbsent(type, key -> new Blame(problem.seconds()));
		at.forEach(component -> blame.components.add(component.id()));
		blame.reasons.merge(reason, requests, Double::sum);
		blame.lost[now.second()] += requests;
	}

	private Bottleneck worst(List<Second> timeline, double all) {
		Map.Entry<String, Blame> worst = null;
		for (Map.Entry<String, Blame> entry : blames.entrySet()) {
			if (worst == null || entry.getValue().total() > worst.getValue().total()) {
				worst = entry;
			}
		}
		// Rounding leaves tiny amounts behind. Less than one request is nothing.
		if (worst == null || worst.getValue().total() < 1) {
			return null;
		}
		double[] lost = worst.getValue().lost;
		int worstSecond = 0;
		for (int second = 1; second < lost.length; second++) {
			if (lost[second] > lost[worstSecond]) {
				worstSecond = second;
			}
		}
		int start = worstSecond;
		while (start > 0 && lost[start - 1] > 0) {
			start--;
		}
		Map<Reason, Double> reasons = worst.getValue().reasons;
		Reason main = null;
		for (Reason reason : reasons.keySet()) {
			if (main == null || reasons.get(reason) > reasons.get(main)) {
				main = reason;
			}
		}
		return new Bottleneck(List.copyOf(worst.getValue().components), main, worst.getValue().total(), all, worstSecond,
				main == Reason.OUTAGE ? null : wentDown(timeline, start, worst.getKey()));
	}

	/** A component of another type that went down in the second the trouble began, or the one before. */
	private String wentDown(List<Second> timeline, int start, String type) {
		for (int second = StrictMath.max(1, start - 1); second <= start; second++) {
			List<ComponentSecond> before = timeline.get(second - 1).components();
			for (ComponentSecond now : timeline.get(second).components()) {
				if (now.state() == State.DOWN && !now.type().equals(type) && !type.equals(problem.extras().needs().get(now.type()))
						&& before.stream().noneMatch(c -> c.id().equals(now.id()) && c.state() == State.DOWN)) {
					return now.id();
				}
			}
		}
		return null;
	}

	private static ComponentSecond slowest(List<ComponentSecond> components) {
		ComponentSecond slowest = components.getFirst();
		for (ComponentSecond component : components) {
			if (component.delayMs() > slowest.delayMs()) {
				slowest = component;
			}
		}
		return slowest;
	}

	private Role role(ComponentSecond component) {
		return components.find(component.type()).role();
	}
}
