package game.engine;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.stream.Stream;

import game.engine.Design.Link;
import game.engine.Design.Node;
import game.engine.InvalidDesignException.Issue;
import game.engine.Problem.Effect;
import game.engine.Problem.Failure;
import game.engine.Problem.Flow;
import game.engine.Problem.Kind;
import game.engine.Problem.Move;
import game.engine.Problem.Popular;
import game.engine.Result.ComponentSecond;
import game.engine.Result.Second;
import game.engine.Result.Shard;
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

		/** Answered by a replica that was too far behind, or by a database that does not have the record. */
		private List<Parcel> outdated;

		/** Whether records that move are already asked for in their new place. */
		private boolean switched;

		private final Map<Station, Shard> shardsNow = new LinkedHashMap<>();

		/** Writes that got through each database this second, where every record needs its own id. */
		private Map<Station, List<Parcel>> saved;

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
			if (problem.move() != null) {
				List<Station> shards = shards();
				shards.stream()
					.filter(shard -> !problem.move().from().contains(shard.id))
					.forEach(shard -> shard.addChanges(problem.move().records() / shards.size()));
			}
		}

		/** Databases behind sharding. Their number decides which records they have, so here their ids matter. */
		private List<Station> shards() {
			return byNumber(stations.stream()
				.filter(station -> station.spec.role() == Role.SHARDER)
				.flatMap(sharder -> nextWith(sharder, Role.DATABASE).stream()));
		}

		private static List<Station> byNumber(Stream<Station> some) {
			return some.sorted(Comparator.comparing((Station station) -> station.id.length()).thenComparing(station -> station.id))
				.toList();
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
				for (Station station : stations) {
					if (station.leavesEvery() != null && second > 0 && second % station.leavesEvery() == 0) {
						station.forget();
					}
				}
				answered = new ArrayList<>();
				outdated = new ArrayList<>();
				saved = new LinkedHashMap<>();
				stations.forEach(this::step);
				Map<Station, Double> taken = refuseTakenIds();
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

				shardsNow.forEach(Station::noteShard);
				noteIds(taken);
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
					List<Station> issuers = problem.uniqueIds() ? issuers(station) : List.of();
					for (Parcel parcel : station.serve(up, slowBy, balance)) {
						if (parcel.kind() == Kind.READ && !caches.isEmpty()) {
							Parcel part = split(parcel, 1.0 / caches.size(), 0);
							caches.forEach(cache -> {
								cache.lookups.add(new Lookup(station, part));
								station.noteAsked(cache, part.requests());
							});
						}
						else if (parcel.kind() == Kind.WRITE && !issuers.isEmpty()) {
							Parcel part = split(parcel, 1.0 / issuers.size(), 0);
							issuers.forEach(issuer -> {
								issuer.lookups.add(new Lookup(station, part));
								station.noteAsked(issuer, part.requests());
							});
						}
						else {
							send(station, parcel);
						}
					}
				}
				case ISSUER -> {
					double share = station.issue(up, slowBy, balance);
					for (Lookup lookup : station.lookups) {
						if (share > 0) {
							send(lookup.server(), split(lookup.parcel(), share, station.report().delayMs()).numbered());
						}
					}
					station.lookups = new ArrayList<>();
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
					List<Parcel> done = through;
					if (problem.uniqueIds()) {
						// Whether these keep their id is only known once every database has had its turn.
						saved.put(station, through.stream().filter(parcel -> parcel.kind() == Kind.WRITE).toList());
						done = through.stream().filter(parcel -> parcel.kind() != Kind.WRITE).toList();
					}
					answer(done, astray(station) + (switched ? missing(station) : 0));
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
					answer(through, station.behindSeconds() > problem.maxLagSeconds() ? 1 : astray(station));
				}
				case SHARDER -> {
					List<Station> shards = shards();
					boolean now = move(station, shards);
					share(station, shards, station.serve(up, slowBy, balance), now);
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
					List<Parcel> through = station.serve(up, slowBy, balance);
					if (station.spec.healthCheckSeconds() > 0) {
						balance(station, through);
					}
					else {
						// Evenly, because unlike a balancer it does not look who is up.
						for (Parcel parcel : through) {
							station.next.forEach(next -> next.inbox.add(split(parcel, 1.0 / station.next.size(), 0)));
						}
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

		/** ID generators this server can ask now. One that is down refuses at once, so it only counts if there is no other. */
		private List<Station> issuers(Station server) {
			List<Station> all = nextWith(server, Role.ISSUER);
			List<Station> open = all.stream().filter(issuer -> isUp(issuer, second)).toList();
			return open.isEmpty() ? all : open;
		}

		/**
		 * A write without an id gets the next number of its database. Each database counts for itself, 1, 2, 3 and so on. So
		 * the only numbers not taken yet are those beyond what the furthest one has handed out, and the rest is refused.
		 *
		 * @return how many each database refused, for those that count
		 */
		private Map<Station, Double> refuseTakenIds() {
			double before = furthest();
			double given = 0;
			for (Map.Entry<Station, List<Parcel>> each : saved.entrySet()) {
				double own = 0;
				for (Parcel parcel : each.getValue()) {
					own += parcel.requests() * (1 - parcel.withId());
				}
				each.getKey().count(own);
				given += own;
			}
			// One database never hands out a number twice.
			double refused = given == 0 || saved.size() < 2 ? 0 : StrictMath.max(0, 1 - (furthest() - before) / given);
			Map<Station, Double> taken = new LinkedHashMap<>();
			saved.forEach((database, parcels) -> {
				double here = 0;
				for (Parcel parcel : parcels) {
					double lost = refused * (1 - parcel.withId());
					here += parcel.requests() * lost;
					if (lost < 1) {
						answered.add(split(parcel, 1 - lost, 0));
					}
					if (lost > 0) {
						database.failAll(List.of(split(parcel, lost, 0)));
					}
				}
				if (parcels.stream().anyMatch(parcel -> parcel.withId() < 1)) {
					taken.put(database, here);
				}
			});
			return taken;
		}

		private double furthest() {
			return saved.keySet().stream().mapToDouble(Station::counted).max().orElse(0);
		}

		private void noteIds(Map<Station, Double> taken) {
			taken.forEach((database, refused) -> database.noteIds(null, refused));
			if (problem.uniqueIds()) {
				List<Station> issuers = byNumber(stations.stream().filter(station -> station.spec.role() == Role.ISSUER));
				issuers.forEach(issuer -> issuer.noteIds(issuers.indexOf(issuer) + 1, 0));
			}
		}

		private void lookUp(Station cache, boolean up, double slowBy) {
			double reached = cache.lookUp(up, slowBy, balance);
			double hits = reached * cache.popularShare() * cache.warmth();
			for (Lookup lookup : cache.lookups) {
				if (hits > 0) {
					answered.add(split(lookup.parcel(), hits, cache.report().delayMs()));
				}
				double misses = reached * cache.popularShare() - hits;
				if (cache.spec.combines() && misses > 0) {
					// One of them fetches each missing item. The others wait for that answer.
					Parcel same = split(lookup.parcel(), misses, cache.report().delayMs());
					double fetches = StrictMath.min(same.amount(), cache.missing() * same.amount() / (cache.report().received() * misses));
					cache.noteFetched(send(lookup.server(), same.combined(fetches)), fetches);
					send(lookup.server(), rest(lookup.parcel(), 1 - hits - misses, reached, cache));
					continue;
				}
				List<Station> from = send(lookup.server(), rest(lookup.parcel(), 1 - hits, reached, cache));
				if (up) {
					cache.noteFetched(from, lookup.parcel().amount() * misses);
				}
			}
			cache.lookups = new ArrayList<>();
			if (up) {
				cache.noteHits(hits);
			}
		}

		/** What a cache could not answer, which asks for popular items less often than before. */
		private static Parcel rest(Parcel parcel, double share, double reached, Station cache) {
			Parcel part = split(parcel, share, cache.report().delayMs());
			double others = 1 - cache.popularShare();
			return new Parcel(part.kind(), part.amount(), part.delayMs(), null, part.each(),
					share == 0 ? 0 : StrictMath.max(0, 1 - others / share), part.withId());
		}

		private static Parcel split(Parcel parcel, double share, double extraMs) {
			return parcel.with(parcel.amount() * share, parcel.delayMs() + extraMs);
		}

		/** Copies records to new databases. @return whether requests for them switch over in this second */
		private boolean move(Station sharder, List<Station> shards) {
			Move move = problem.move();
			if (move == null) {
				return false;
			}
			shards.forEach(shard -> shard.copyOut(0));
			if (switched) {
				return false;
			}
			List<Station> old = shards.stream().filter(shard -> move.from().contains(shard.id)).toList();
			List<Station> added = shards.stream().filter(shard -> !old.contains(shard)).toList();
			if (added.isEmpty()) {
				return false;
			}
			if (!sharder.spec.waitsForCopy() && second >= move.earlyAt()) {
				switched = true;
			}
			else {
				double copied = 0;
				for (Station shard : added) {
					copied += shard.copy(isUp(shard, second) ? move.copyPerSecond() : 0);
				}
				double fromEach = copied / old.size();
				old.forEach(shard -> shard.copyOut(fromEach));
				switched = sharder.spec.waitsForCopy() && added.stream().allMatch(shard -> shard.behind() == 0);
			}
			return switched;
		}

		/** @param wrong share of reads that do not find what they came for */
		private void answer(List<Parcel> parcels, double wrong) {
			for (Parcel parcel : parcels) {
				double share = parcel.kind() == Kind.READ ? wrong : 0;
				if (share < 1) {
					answered.add(parcel.with(parcel.amount() * (1 - share), parcel.delayMs()));
				}
				if (share > 0) {
					outdated.add(parcel.with(parcel.amount() * share, parcel.delayMs()));
				}
			}
		}

		/**
		 * Share of reads that ask the wrong database. With several databases and no sharding, a record is in whichever one
		 * its write happened to reach, and nobody knows which. Only counts where sharding is there to solve it.
		 */
		private double astray(Station station) {
			if (problem.offered().stream().noneMatch(type -> components.find(type).role() == Role.SHARDER)) {
				return 0;
			}
			List<Station> databases = stations.stream().filter(each -> each.spec.role() == Role.DATABASE).toList();
			if (databases.size() < 2 || stations.stream().anyMatch(each -> each.spec.role() == Role.SHARDER)) {
				return 0;
			}
			long has = databases.stream().filter(each -> each == station || each.next.contains(station)).count();
			return 1 - (double) has / databases.size();
		}

		/** Share of its records a new database does not have. */
		private double missing(Station shard) {
			return problem.move() == null ? 0
					: StrictMath.min(1, shard.behind() / (problem.move().records() / shards().size()));
		}

		/** Sends every request to the database that has its record. */
		private void share(Station sharder, List<Station> shards, List<Parcel> parcels, boolean switching) {
			Move move = problem.move();
			List<Station> owners = move == null || switched ? shards
					: shards.stream().filter(shard -> move.from().contains(shard.id)).toList();
			Map<Station, Double> popular = new LinkedHashMap<>();
			double together = parcels.stream()
				.filter(parcel -> parcel.kind() == Kind.READ)
				.mapToDouble(parcel -> parcel.amount() * popularShare(parcel))
				.sum();
			for (Parcel parcel : parcels) {
				if (parcel.kind() == Kind.WRITE) {
					// Until the switch, a change to a record that moves has to be copied as well.
					shards.stream()
						.filter(shard -> !owners.contains(shard))
						.forEach(shard -> shard.addChanges(parcel.amount() / shards.size()));
				}
				Popular items = problem.popular().get(parcel.kind());
				double share = popularShare(parcel);
				for (int i = 0; i < owners.size(); i++) {
					Station owner = owners.get(i);
					double held = move != null && switching && !move.from().contains(owner.id) ? move.pauseMs() : 0;
					ask(sharder, owner, split(parcel, (1 - share) / owners.size(), held));
					if (share == 0) {
						continue;
					}
					int here = (items.items() + owners.size() - 1 - i) / owners.size();
					Parcel same = split(parcel, share * here / items.items(), held);
					if (sharder.spec.combines() && parcel.kind() == Kind.READ && same.amount() > 0) {
						// While one query for a record is on its way, everyone else who wants that record waits for it.
						double queries = here * 1000 / owner.spec.delayMs() * (parcel.amount() * share / together);
						same = same.combined(StrictMath.min(same.amount(), queries));
					}
					double work = same.amount() * (parcel.kind() == Kind.READ ? problem.queriesPerRead() : problem.queriesPerWrite());
					List<Station> asked = ask(sharder, owner, same);
					asked.forEach(next -> popular.merge(next, work / asked.size(), Double::sum));
				}
			}
			for (int i = 0; i < shards.size(); i++) {
				Station shard = shards.get(i);
				int number = i + 1;
				double copied = move == null ? 1 : 1 - missing(shard);
				shardsNow.put(shard, new Shard(number, shards.size(), popular.getOrDefault(shard, 0.0), copied, owners.contains(shard)));
				nextWith(shard, Role.REPLICA).stream()
					.filter(sharder.next::contains)
					.forEach(copy -> shardsNow.put(copy, new Shard(number, shards.size(), popular.getOrDefault(copy, 0.0), 1, true)));
			}
		}

		/** How much of this asks for something popular. */
		private double popularShare(Parcel parcel) {
			Popular items = problem.popular().get(parcel.kind());
			return items == null ? 0 : parcel.popular() == null ? items.share() : parcel.popular();
		}

		/** Reads go to copies of that one database, if it has any behind the same sharding. */
		private List<Station> ask(Station sharder, Station owner, Parcel parcel) {
			List<Station> copies = parcel.kind() != Kind.READ ? List.of() : nextWith(owner, Role.REPLICA).stream()
				.filter(copy -> sharder.next.contains(copy) && isUp(copy, second))
				.toList();
			List<Station> asked = copies.isEmpty() ? List.of(owner) : copies;
			for (Station next : asked) {
				Parcel part = parcel.with(parcel.amount() / asked.size(), parcel.delayMs());
				if (part.amount() > 0) {
					next.inbox.add(part);
					sharder.noteAsked(next, part.requests());
				}
			}
			return asked;
		}

		/** Hands requests to the first kind of component behind this one that can take them. */
		private List<Station> send(Station station, Parcel parcel) {
			for (Role role : station.spec.role().asks(parcel.kind())) {
				// A replica that is down refuses at once, so the server asks elsewhere straight away.
				List<Station> open = nextWith(station, role).stream()
					.filter(next -> role != Role.REPLICA || isUp(next, second))
					.toList();
				for (Station next : open) {
					Parcel part = parcel.with(parcel.amount() / open.size(), parcel.delayMs());
					next.inbox.add(part);
					station.noteAsked(next, part.requests());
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
