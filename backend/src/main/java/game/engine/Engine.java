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
import game.engine.Station.Lookup;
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

		return new Run(design, problem, seed).play();
	}

	/** Everything that changes while one design is being tested. */
	private final class Run {

		private final Problem problem;

		private final List<Station> stations = new ArrayList<>();

		private final double[] variation;

		/** Which component each failure hits. */
		private final Map<Failure, Station> targets = new LinkedHashMap<>();

		private int second;

		private List<Parcel> answered;

		/** Answered by a replica that was too far behind. */
		private List<Parcel> outdated;

		Run(Design design, Problem problem, long seed) {
			this.problem = problem;
			connect(design);
			Random random = new Random(seed);
			variation = new double[problem.seconds()];
			for (int i = 0; i < variation.length; i++) {
				variation[i] = 1 + problem.trafficVariation() * (2 * random.nextDouble() - 1);
			}
			// A failure aimed at something the design lacks hits nothing.
			for (Failure failure : problem.failures()) {
				double pick = random.nextDouble();
				List<Station> possible = stations.stream()
					.filter(station -> station.spec.type().equals(failure.type()))
					.filter(station -> failure.node() == null || station.id.equals(failure.node()))
					.toList();
				if (!possible.isEmpty()) {
					targets.put(failure, possible.get((int) (pick * possible.size())));
				}
			}
		}

		private void connect(Design design) {
			Map<String, Station> byId = new TreeMap<>();
			for (Node node : BuildOrder.of(design, components)) {
				Station station = new Station(node.id(), components.find(node.type()), problem);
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
			stations.forEach(Station::handOnWork);
		}

		Result play() {
			List<Second> timeline = new ArrayList<>();
			Score score = new Score(problem, balance);
			Station entry = stations.getFirst();
			double[] retries = new double[Kind.values().length];
			for (second = 0; second < problem.seconds(); second++) {
				// 1. Incoming traffic, with retries from the second before.
				double newRequests = 0;
				double retried = 0;
				for (Kind kind : Kind.values()) {
					double extraMs = kind == Kind.STATIC && entry.spec.role() != Role.CDN ? problem.distanceMs() : 0;
					double fresh = 0;
					for (Flow flow : problem.flows()) {
						if (flow.kind() == kind && second >= flow.from() && second < flow.to()) {
							double amount = flow.perSecond() * variation[second];
							if (flow.callers() == null) {
								fresh += amount;
							}
							else {
								newRequests += amount;
								entry.inbox.add(new Parcel(kind, amount, extraMs, flow.callers()));
							}
						}
					}
					double again = retries[kind.ordinal()];
					newRequests += fresh;
					retried += again;
					if (fresh + again > 0) {
						entry.inbox.add(new Parcel(kind, fresh + again, extraMs));
					}
				}

				// 2 and 3. Push it through, upstream first. Each component serves what it can.
				answered = new ArrayList<>();
				outdated = new ArrayList<>();
				stations.forEach(this::step);
				boolean last = second == problem.seconds() - 1;
				stations.forEach(station -> station.giveUp(second, last, balance));

				// 4. Slow answers keep the servers waiting on them occupied in the next second.
				stations.forEach(Station::noteAnswersFromNext);
				stations.forEach(Station::keepWhatWasFetched);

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
				// Whoever waited too long does not try again.
				for (Station station : stations) {
					failed += station.gaveUp();
				}

				List<ComponentSecond> reports = stations.stream().map(Station::report).toList();
				timeline.add(score.record(second, newRequests, retried, answered, outdated, failed, reports));
			}

			int cost = 0;
			for (Station station : stations) {
				cost += station.spec.cost();
			}
			return score.result(cost, timeline);
		}

		private void step(Station station) {
			boolean up = isUp(station, second);
			double slowBy = slowBy(station);
			switch (station.spec.role()) {
				case BALANCER -> balance(station, station.serve(up, slowBy, balance));
				case SERVER -> {
					List<Station> caches = nextWith(station, Role.CACHE);
					for (Parcel parcel : station.serve(up, slowBy, balance)) {
						if (parcel.kind() == Kind.READ && !caches.isEmpty()) {
							Parcel part = split(parcel, 1.0 / caches.size(), 0);
							caches.forEach(cache -> {
								cache.lookups.add(new Lookup(station, part));
								station.noteAsked(cache, part.amount());
							});
						}
						else {
							send(station, parcel);
						}
					}
				}
				case CACHE -> lookUp(station, up, slowBy);
				case CDN -> {
					List<Parcel> through = station.serve(up, slowBy, balance);
					double hits = station.popularShare() * station.warmth();
					for (Parcel parcel : through) {
						if (parcel.kind() == Kind.STATIC) {
							if (hits > 0) {
							answered.add(split(parcel, hits, 0));
						}
							List<Station> from = send(station, split(parcel, 1 - hits, problem.distanceMs()));
							station.noteFetched(from, parcel.amount() * (station.popularShare() - hits));
						}
						else {
							send(station, parcel);
						}
					}
					if (up) {
						station.noteHits(hits);
					}
				}
				case DATABASE -> {
					List<Parcel> through = station.serve(up, slowBy, balance);
					answered.addAll(through);
					for (Station replica : nextWith(station, Role.REPLICA)) {
						for (Parcel parcel : through) {
							if (parcel.kind() == Kind.WRITE) {
								replica.addChanges(parcel.amount());
							}
						}
					}
				}
				case REPLICA -> {
					station.copy(up, slowBy);
					List<Parcel> through = station.serve(up, slowBy, balance);
					(station.behindSeconds() > problem.maxLagSeconds() ? outdated : answered).addAll(through);
				}
				case QUEUE -> {
					answered.addAll(station.accept(up, slowBy, second, balance));
					if (up) {
						List<Station> workers = nextWith(station, Role.WORKER).stream()
							.filter(worker -> isUp(worker, second))
							.toList();
						answered.addAll(station.handOut(workers,
								workers.stream().map(w -> w.spec.capacity() / slowBy(w)).toList(), second, balance));
					}
				}
				case LIMITER -> {
					station.limit();
					// Evenly, because unlike a balancer it does not look who is up.
					for (Parcel parcel : station.serve(up, slowBy, balance)) {
						station.next.forEach(next -> next.inbox.add(split(parcel, 1.0 / station.next.size(), 0)));
					}
					station.noteLimited();
				}
				case ROOM -> {
					for (Parcel parcel : station.serve(up, slowBy, balance)) {
						if (parcel.kind() == Kind.WRITE) {
							station.join(parcel, second);
						}
						else {
							send(station, parcel);
						}
					}
					station.letIn(up, slowBy, second, balance).forEach(parcel -> send(station, parcel));
				}
				case FILES -> answered.addAll(station.serve(up, slowBy, balance));
				// Its tasks were answered when the queue took them.
				case WORKER -> station.serve(up, slowBy, balance);
			}
		}

		private void lookUp(Station cache, boolean up, double slowBy) {
			double reached = cache.lookUp(up, slowBy, balance);
			double hits = reached * cache.popularShare() * cache.warmth();
			for (Lookup lookup : cache.lookups) {
				if (hits > 0) {
					answered.add(split(lookup.parcel(), hits, cache.report().delayMs()));
				}
				List<Station> from = send(lookup.server(), split(lookup.parcel(), 1 - hits, cache.report().delayMs()));
				if (up) {
					cache.noteFetched(from, lookup.parcel().amount() * (reached * cache.popularShare() - hits));
				}
			}
			cache.lookups = new ArrayList<>();
			if (up) {
				cache.noteHits(hits);
			}
		}

		private static Parcel split(Parcel parcel, double share, double extraMs) {
			return new Parcel(parcel.kind(), parcel.amount() * share, parcel.delayMs() + extraMs);
		}

		/** Hands requests to the first kind of component behind this one that can take them. */
		private List<Station> send(Station station, Parcel parcel) {
			for (Role role : station.spec.role().asks(parcel.kind())) {
				// A replica that is down refuses at once, so the server asks elsewhere straight away.
				List<Station> open = nextWith(station, role).stream()
					.filter(next -> role != Role.REPLICA || isUp(next, second))
					.toList();
				for (Station next : open) {
					Parcel part = new Parcel(parcel.kind(), parcel.amount() / open.size(), parcel.delayMs());
					next.inbox.add(part);
					station.noteAsked(next, part.amount());
				}
				if (!open.isEmpty()) {
					return open;
				}
			}
			if (station.spec.role().answers(parcel.kind())) {
				answered.add(parcel);
			}
			else {
				station.failAll(List.of(parcel));
			}
			return List.of();
		}

		/** Splits traffic evenly, skipping servers that were down when it last looked. */
		private void balance(Station balancer, List<Parcel> parcels) {
			int lastLooked = second - balancer.spec.healthCheckSeconds();
			List<Station> open = balancer.next.stream().filter(next -> isUp(next, lastLooked)).toList();
			if (open.isEmpty()) {
				if (!parcels.isEmpty()) {
					balancer.failAll(parcels);
				}
				return;
			}
			for (Station next : open) {
				for (Parcel parcel : parcels) {
					next.inbox.add(new Parcel(parcel.kind(), parcel.amount() / open.size(), parcel.delayMs()));
				}
			}
		}

		private static List<Station> nextWith(Station station, Role role) {
			return station.next.stream().filter(next -> next.spec.role() == role).toList();
		}

		private boolean isUp(Station station, int second) {
			return targets.entrySet()
				.stream()
				.noneMatch(hit -> hit.getValue() == station && hit.getKey().effect() == Effect.KILL
						&& active(hit.getKey(), second));
		}

		private double slowBy(Station station) {
			double slowBy = 1;
			for (Map.Entry<Failure, Station> hit : targets.entrySet()) {
				if (hit.getValue() == station && hit.getKey().effect() == Effect.SLOW && active(hit.getKey(), second)) {
					slowBy *= hit.getKey().slowBy();
				}
			}
			return slowBy;
		}
	}

	static boolean active(Failure failure, int second) {
		return second >= failure.from() && second < failure.to();
	}
}
