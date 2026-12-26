package game.engine;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

import game.engine.Design.Link;
import game.engine.Design.Node;
import game.engine.InvalidDesignException.Issue;
import game.engine.Problem.Effect;
import game.engine.Problem.Failure;
import game.engine.Problem.Flow;
import game.engine.Problem.Kind;
import game.engine.Result.ComponentSecond;
import game.engine.Result.Second;
import game.engine.Station.Parcel;

/** The one simulation every mode uses. The same design, problem and seed always give the same result. */
public final class Engine {

	private final Components components;

	private final Balance balance;

	public Engine(Components components, Balance balance) {
		this.components = components;
		this.balance = balance;
	}

	/** @throws InvalidDesignException if the graph cannot be run */
	public Result run(Design design, Problem problem, long seed) {
		List<Issue> issues = DesignCheck.graph(design, components);
		if (!issues.isEmpty()) {
			throw new InvalidDesignException(issues);
		}

		List<Station> stations = stations(design);
		Station entry = stations.getFirst();
		Random random = new Random(seed);
		double[] variation = new double[problem.seconds()];
		for (int second = 0; second < variation.length; second++) {
			variation[second] = 1 + problem.trafficVariation() * (2 * random.nextDouble() - 1);
		}
		Map<Failure, Station> targets = targets(problem, stations, random);

		List<Second> timeline = new ArrayList<>();
		Score score = new Score(problem, balance);
		double[] retries = new double[Kind.values().length];
		for (int second = 0; second < problem.seconds(); second++) {
			// 1. Incoming traffic, with retries from the second before.
			double newRequests = 0;
			double retried = 0;
			for (Kind kind : Kind.values()) {
				double fresh = 0;
				for (Flow flow : problem.flows()) {
					if (flow.kind() == kind && second >= flow.from() && second < flow.to()) {
						fresh += flow.perSecond() * variation[second];
					}
				}
				double again = retries[kind.ordinal()];
				newRequests += fresh;
				retried += again;
				if (fresh + again > 0) {
					entry.inbox.add(new Parcel(kind, fresh + again, 0));
				}
			}

			// 2 and 3. Push it through, upstream first. Each component serves what it can.
			List<Parcel> answered = new ArrayList<>();
			for (Station station : stations) {
				List<Parcel> through = station.serve(isUp(station, second, targets), slowBy(station, second, targets),
						balance);
				if (station.next.isEmpty()) {
					answered.addAll(through);
				}
				else {
					forward(station, through, second, targets);
				}
			}

			// 4. Slow answers keep the servers waiting on them occupied in the next second.
			stations.forEach(Station::noteAnswersFromNext);

			// 5. Part of the errors come back as retries.
			double failed = 0;
			for (Kind kind : Kind.values()) {
				double failedOfKind = 0;
				for (Station station : stations) {
					failedOfKind += station.failed(kind);
				}
				retries[kind.ordinal()] = failedOfKind * balance.retryShare();
				failed += failedOfKind;
			}

			List<ComponentSecond> reports = stations.stream().map(Station::report).toList();
			timeline.add(score.record(second, newRequests, retried, answered, failed, reports));
		}

		int cost = 0;
		for (Station station : stations) {
			cost += station.spec.cost();
		}
		return score.result(cost, timeline);
	}

	private List<Station> stations(Design design) {
		Map<String, Station> byId = new TreeMap<>();
		List<Station> stations = new ArrayList<>();
		for (Node node : BuildOrder.of(design)) {
			Station station = new Station(node.id(), components.find(node.type()));
			byId.put(node.id(), station);
			stations.add(station);
		}
		// Following the fixed order here keeps each station's "next" list in that order too.
		for (Station to : stations) {
			for (Link link : design.links()) {
				if (link.to().equals(to.id) && !link.from().equals(Design.USERS)) {
					byId.get(link.from()).next.add(to);
				}
			}
		}
		return stations;
	}

	/** Picks which component each failure hits. A failure aimed at something the design lacks hits nothing. */
	private static Map<Failure, Station> targets(Problem problem, List<Station> stations, Random random) {
		Map<Failure, Station> targets = new LinkedHashMap<>();
		for (Failure failure : problem.failures()) {
			double pick = random.nextDouble();
			List<Station> possible = stations.stream()
				.filter(station -> station.spec.type().equals(failure.type()))
				.toList();
			if (!possible.isEmpty()) {
				targets.put(failure, possible.get((int) (pick * possible.size())));
			}
		}
		return targets;
	}

	private static boolean isUp(Station station, int second, Map<Failure, Station> targets) {
		return targets.entrySet()
			.stream()
			.noneMatch(hit -> hit.getValue() == station && hit.getKey().effect() == Effect.KILL
					&& active(hit.getKey(), second));
	}

	private static double slowBy(Station station, int second, Map<Failure, Station> targets) {
		double slowBy = 1;
		for (Map.Entry<Failure, Station> hit : targets.entrySet()) {
			if (hit.getValue() == station && hit.getKey().effect() == Effect.SLOW && active(hit.getKey(), second)) {
				slowBy *= hit.getKey().slowBy();
			}
		}
		return slowBy;
	}

	static boolean active(Failure failure, int second) {
		return second >= failure.from() && second < failure.to();
	}

	/** Splits traffic evenly. A component with health checks skips those that were down when it last looked. */
	private static void forward(Station station, List<Parcel> parcels, int second, Map<Failure, Station> targets) {
		int lastLooked = second - station.spec.healthCheckSeconds();
		List<Station> open = station.spec.healthCheckSeconds() == 0 ? station.next
				: station.next.stream().filter(next -> isUp(next, lastLooked, targets)).toList();
		if (open.isEmpty()) {
			if (!parcels.isEmpty()) {
				station.failAll(parcels);
			}
			return;
		}
		for (Station next : open) {
			for (Parcel parcel : parcels) {
				next.inbox.add(new Parcel(parcel.kind(), parcel.amount() / open.size(), parcel.delayMs()));
			}
		}
	}
}
