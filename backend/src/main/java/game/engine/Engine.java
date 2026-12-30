package game.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.stream.Stream;

import game.engine.Component.Signal;
import game.engine.Component.Special;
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

	/**
	 * What a run depends on. Two designs with the same shape get the same score, such as when one of two equal servers loses its
	 * cache, whichever of them it is. Behind sharding, databases keep their ids, because those decide which records they have.
	 */
	public String shape(Design design, Problem problem) {
		List<Node> nodes = BuildOrder.of(design, components);
		List<String> ids = nodes.stream().map(Node::id).toList();
		boolean sharded = nodes.stream().anyMatch(node -> components.find(node.type()).role() == Role.SHARDER);
		StringBuilder shape = new StringBuilder();
		for (Node node : nodes) {
			shape.append(node.type());
			if (sharded && components.find(node.type()).role() == Role.DATABASE || problem.failures().stream().anyMatch(failure -> node.id().equals(failure.node()))) {
				shape.append(' ').append(node.id());
			}
			design.links().stream().filter(link -> link.from().equals(node.id())).mapToInt(link -> ids.indexOf(link.to())).sorted()
				.forEach(to -> shape.append(' ').append(to));
			shape.append('\n');
		}
		return shape.toString();
	}

	/** Everything that changes while one design is being tested. */
	private final class Run {

		private final Problem problem;

		private final List<Station> stations = new ArrayList<>();

		private final double[] variation;

		/** Which component each failure hits. */
		private final Map<Failure, Station> targets = new LinkedHashMap<>();

		/** Where the record of a hot key is, as a share of the way through the databases that could have it. */
		private final double hotPlace;

		/** Databases behind sharding. Their number decides which records they have, so here their ids matter. */
		private List<Station> shards;

		private List<Station> keyStores;

		/** By number. */
		private List<Station> issuers;

		/** For each autoscaler, the servers behind the same load balancers. */
		private final Map<Station, List<Station>> grouped = new LinkedHashMap<>();

		/** For each database and replica, the share of reads that ask the wrong one. */
		private final Map<Station, Double> astray = new HashMap<>();

		private int second;

		private List<Parcel> answered;

		/** Answered by a replica that was too far behind, or by a database that does not have the record. */
		private List<Parcel> outdated;

		/** Whether records that move are already asked for in their new place. */
		private boolean switched;

		private final Map<Station, Shard> shardsNow = new LinkedHashMap<>();

		/** Writes that got through each database this second, where every record needs its own id. */
		private Map<Station, List<Parcel>> saved;

		/** Writes that were done although they had been done before. */
		private List<Parcel> repeated;

		/** Writes that got done this second and whose answer got lost. */
		private double unheard;

		/** Of the writes that come back although they were done, the share that a key store still knows about. */
		private double known = 1;

		/** For everything that has a standby, which of the two is asked now. */
		private final Map<Station, Station> inCharge = new LinkedHashMap<>();

		private final Map<Station, Station> standbys = new LinkedHashMap<>();

		Run(Design design, Problem problem, long seed) {
			this.problem = problem;
			connect(design);
			Random random = new Random(seed);
			variation = new double[problem.seconds()];
			for (int i = 0; i < variation.length; i++) {
				variation[i] = 1 + problem.trafficVariation() * (2 * random.nextDouble() - 1);
			}
			hotPlace = new Random(~seed).nextDouble();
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
						byId.get(link.from()).connect(to);
					}
				}
			}
			stations.forEach(Station::handOnWork);
			for (Station main : stations) {
				main.next(Role.STANDBY).stream().findFirst().ifPresent(standby -> {
					standbys.put(main, standby);
					inCharge.put(main, main);
				});
			}
			for (Station scaler : with(Role.SCALER)) {
				grouped.put(scaler, stations.stream()
					.filter(balancer -> balancer.next.contains(scaler))
					.flatMap(balancer -> balancer.next(Role.SERVER).stream())
					.distinct()
					.toList());
				if (scaler.spec.special().scaling().signal() == Signal.CLOCK) {
					scaler.grow(scaler.spec.special().scaling().most());
					grouped.get(scaler).forEach(server -> server.grow(scaler.size()));
				}
			}
			keyStores = with(Role.KEYS);
			issuers = byNumber(with(Role.ISSUER).stream());
			shards = byNumber(with(Role.SHARDER).stream().flatMap(sharder -> sharder.next(Role.DATABASE).stream()));
			for (Station station : stations) {
				if (station.spec.role() == Role.DATABASE || station.spec.role() == Role.REPLICA) {
					astray.put(station, astray(station));
				}
			}
			if (problem.move() != null) {
				shards.stream()
					.filter(shard -> !problem.move().from().contains(shard.id))
					.forEach(shard -> shard.addChanges(problem.move().records() / shards.size()));
			}
		}

		private List<Station> with(Role role) {
			return stations.stream().filter(station -> station.spec.role() == role).toList();
		}

		private static List<Station> byNumber(Stream<Station> some) {
			return some.sorted(Comparator.comparing((Station station) -> station.id.length()).thenComparing(station -> station.id))
				.toList();
		}

		Result play() {
			List<Second> timeline = new ArrayList<>();
			Score score = new Score(problem, balance);
			Station entry = stations.getFirst();
			Special pacer = with(Role.PACER).stream().map(station -> station.spec.special()).findFirst().orElse(null);
			List<Station> breakers = with(Role.BREAKER);
			List<Station> shedders = with(Role.SHEDDER);
			Double usual = problem.extras().retryShare();
			Retries retries = new Retries(problem.seconds(), usual == null ? balance.retryShare() : usual, pacer);
			double comeBack = 0;
			for (second = 0; second < problem.seconds(); second++) {
				look();
				// 1. Incoming traffic, with retries from the seconds before.
				double newRequests = 0;
				double[] firstTime = new double[Kind.values().length];
				double retried = 0;
				double surge = 1;
				for (Failure failure : problem.failures()) {
					surge *= failure.effect() == Effect.SPIKE && active(failure, second) ? failure.slowBy() : 1;
				}
				for (Kind kind : Kind.values()) {
					double extraMs = kind == Kind.STATIC && entry.spec.role() != Role.CDN ? problem.distanceMs() : 0;
					double fresh = 0;
					for (Flow flow : problem.flows()) {
						if (flow.kind() == kind && second >= flow.from() && second < flow.to()) {
							double amount = flow.perSecond() * variation[second] * surge;
							if (flow.callers() == null) {
								fresh += amount;
							}
							else {
								newRequests += amount;
								firstTime[kind.ordinal()] += amount;
								entry.inbox.add(new Parcel(kind, amount, extraMs, flow.callers()));
							}
						}
					}
					double hot = kind == Kind.READ ? fresh * hotKeyShare() : 0;
					if (hot > 0) {
						newRequests += hot;
						entry.inbox.add(new Parcel(kind, hot, extraMs, null, 1, null, 0, true));
					}
					double again = retries.due(kind, second);
					newRequests += fresh;
					firstTime[kind.ordinal()] += fresh + hot;
					retried += again;
					if (fresh + again > 0) {
						entry.inbox.add(new Parcel(kind, fresh + again, extraMs));
					}
				}
				if (comeBack > 0) {
					retried += comeBack;
					entry.inbox.add(new Parcel(Kind.WRITE, comeBack, 0, null, 1, null, 0, false, true));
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
				repeated = new ArrayList<>();
				unheard = 0;
				stations.forEach(this::step);
				Map<Station, Double> taken = refuseTakenIds();
				boolean last = second == problem.seconds() - 1;
				stations.forEach(station -> station.giveUp(second, last, balance));

				// 4. Slow answers keep the servers waiting on them occupied in the next second.
				stations.forEach(Station::noteAnswersFromNext);
				stations.forEach(Station::keepWhatWasFetched);
				stations.forEach(Station::keepHot);
				breakers.forEach(breaker -> breaker.probe(problem.delayLimitMs(), balance.breaker()));
				shedders.forEach(shedder -> shedder.findRoom(busiestBehind(shedder), balance.shedding()));

				// 5. Part of the errors come back as retries.
				double failed = 0;
				for (Kind kind : Kind.values()) {
					double failedOfKind = 0;
					for (Station station : stations) {
						failedOfKind += station.failed(kind);
					}
					retries.failed(kind, second, firstTime[kind.ordinal()], failedOfKind);
					failed += failedOfKind;
				}
				double failedAgain = 0;
				for (Station station : stations) {
					failedAgain += station.failedAgain();
				}
				failed += failedAgain;
				// An app that hears nothing always asks again.
				comeBack = failedAgain + unheard;
				known = comeBack == 0 ? 1 : (failedAgain * known + unheard) / comeBack;
				// Whoever waited too long does not try again.
				for (Station station : stations) {
					failed += station.gaveUp();
				}

				shardsNow.forEach(Station::noteShard);
				noteIds(taken);
				List<ComponentSecond> reports = new ArrayList<>();
				for (Station station : stations) {
					station.noteSize(isScaled(station));
					reports.add(station.report());
				}
				timeline.add(score.record(second, newRequests, retried, answered, outdated, repeated, failed, Collections.unmodifiableList(reports)));
				scale();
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
					List<Station> caches = station.next(Role.CACHE);
					List<Station> keyStores = station.next(Role.KEYS);
					List<Station> issuers = !keyStores.isEmpty() ? keyStores : problem.uniqueIds() ? issuers(station) : List.of();
					for (Parcel done : station.serve(up, slowBy, balance)) {
						Parcel parcel = split(done, 1, problem.extras().networkMs());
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
				case KEYS -> {
					double share = station.issue(up, slowBy, balance);
					for (Lookup lookup : station.lookups) {
						Parcel parcel = split(lookup.parcel(), share, station.report().delayMs());
						if (parcel.amount() == 0) {
							continue;
						}
						if (parcel.done() && known > 0) {
							// It still has the answer from the first time.
							answered.add(split(parcel, known, 0));
						}
						if (!parcel.done() || known < 1) {
							send(lookup.server(), split(parcel, parcel.done() ? 1 - known : 1, 0));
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
				case DATABASE -> database(station, station, up, slowBy);
				case STANDBY -> {
					Station main = stations.stream().filter(each -> standbys.get(each) == station).findFirst().orElse(null);
					if (main == null || inCharge.get(main) != station) {
						catchUp(main, station, up, slowBy);
						station.serve(up, slowBy, balance);
					}
					else if (main.spec.role() == Role.DATABASE) {
						database(main, station, up, slowBy);
					}
					else {
						answered.addAll(station.serve(up, slowBy, balance));
					}
				}
				case REPLICA -> {
					station.copy(up, slowBy);
					List<Parcel> through = station.serve(up, slowBy, balance);
					answer(through, station.behindSeconds() > problem.maxLagSeconds() ? 1 : astray.get(station));
				}
				case SEARCH_INDEX, GEO_INDEX, FEED -> {
					station.copy(up, slowBy);
					answer(station.serve(up, slowBy, balance), station.behindSeconds() > problem.maxLagSeconds() ? 1 : 0);
				}
				case REGION -> {
					boolean canCopy = stations.stream().anyMatch(each -> each.spec.role() == Role.DATABASE && each.wasUp(second));
					station.copy(up && canCopy, slowBy);
					answer(station.serve(up, slowBy, balance), station.behindSeconds() > problem.maxLagSeconds() ? 1 : 0);
				}
				case ROUTER -> route(station, station.serve(up, slowBy, balance));
				case PACER -> station.serve(up, slowBy, balance).forEach(parcel -> send(station, parcel));
				case SHEDDER -> {
					station.shed(problem.extras().critical());
					station.serve(up, slowBy, balance).forEach(parcel -> send(station, parcel));
					station.noteLimited();
				}
				case SHARDER -> {
					boolean now = move(station);
					share(station, station.serve(up, slowBy, balance), now);
				}
				case QUEUE -> {
					answered.addAll(station.accept(up, slowBy, second, balance));
					if (up) {
						List<Station> workers = up(station.next(Role.WORKER));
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
				case BREAKER -> {
					double open = station.openShare();
					for (Parcel parcel : station.serve(up, slowBy, balance)) {
						if (open < 1) {
							station.failAll(List.of(split(parcel, 1 - open, 0)));
						}
						send(station, split(parcel, open, 0));
					}
				}
				// Whoever looks at these only wants to know whether they are up.
				case CHECKER, SCALER, KEEPER -> station.serve(up, slowBy, balance);
				case FILES -> answered.addAll(station.serve(up, slowBy, balance));
				// Its tasks were answered when the queue took them.
				case WORKER -> station.serve(up, slowBy, balance);
			}
		}

		/** ID generators this server can ask now. One that is down refuses at once, so it only counts if there is no other. */
		private List<Station> issuers(Station server) {
			List<Station> all = server.next(Role.ISSUER);
			List<Station> open = up(all);
			return open.isEmpty() ? all : open;
		}

		/**
		 * A write without an id gets the next number of its database. Each database counts for itself, 1, 2, 3 and so on. So
		 * the only numbers not taken yet are those beyond what the furthest one has handed out, and the rest is refused.
		 *
		 * @return how many each database refused, for those that count
		 */
		private Map<Station, Double> refuseTakenIds() {
			if (saved.isEmpty()) {
				return Map.of();
			}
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
			for (int i = 0; i < issuers.size() && problem.uniqueIds(); i++) {
				issuers.get(i).noteIds(i + 1, 0);
			}
		}

		private void lookUp(Station cache, boolean up, double slowBy) {
			double reached = cache.lookUp(up, slowBy, balance);
			double hits = reached * cache.popularShare() * cache.warmth();
			double all = 0;
			double hot = 0;
			for (Lookup lookup : cache.lookups) {
				all += lookup.parcel().amount();
				if (lookup.parcel().hot()) {
					double had = cache.hasHot() ? reached : 0;
					hot += lookup.parcel().amount();
					if (had > 0) {
						answered.add(split(lookup.parcel(), had, cache.report().delayMs()));
					}
					if (had < 1) {
						List<Station> from = send(lookup.server(), split(lookup.parcel(), 1 - had, cache.report().delayMs()));
						if (up) {
							cache.noteHotFetched(from);
						}
					}
					continue;
				}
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
				cache.noteHits(hot == 0 ? hits : (hits * (all - hot) + (cache.hasHot() ? reached : 0) * hot) / all);
			}
		}

		/** What a cache could not answer, which asks for popular items less often than before. */
		private static Parcel rest(Parcel parcel, double share, double reached, Station cache) {
			Parcel part = split(parcel, share, cache.report().delayMs());
			double others = 1 - cache.popularShare();
			return new Parcel(part.kind(), part.amount(), part.delayMs(), null, part.each(),
					share == 0 ? 0 : StrictMath.max(0, 1 - others / share), part.withId(), false);
		}

		private static Parcel split(Parcel parcel, double share, double extraMs) {
			return parcel.with(parcel.amount() * share, parcel.delayMs() + extraMs);
		}

		/** Copies records to new databases. @return whether requests for them switch over in this second */
		private boolean move(Station sharder) {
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
				double share = parcel.kind().looksUp() ? wrong : 0;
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
			if (components.components().stream().noneMatch(part -> part.role() == Role.SHARDER && problem.pool().contains(part.type()))) {
				return 0;
			}
			List<Station> databases = with(Role.DATABASE);
			if (databases.size() < 2 || !with(Role.SHARDER).isEmpty()) {
				return 0;
			}
			long has = databases.stream().filter(each -> each == station || each.next.contains(station)).count();
			return 1 - (double) has / databases.size();
		}

		/** Share of its records a new database does not have. */
		private double missing(Station shard) {
			return problem.move() == null ? 0
					: StrictMath.min(1, shard.behind() / (problem.move().records() / shards.size()));
		}

		/** Sends every request to the database that has its record. */
		private void share(Station sharder, List<Parcel> parcels, boolean switching) {
			Move move = problem.move();
			List<Station> owners = move == null || switched ? shards
					: shards.stream().filter(shard -> move.from().contains(shard.id)).toList();
			Map<Station, Double> popular = new LinkedHashMap<>();
			double together = parcels.stream()
				.filter(parcel -> parcel.kind() == Kind.READ && !parcel.hot())
				.mapToDouble(parcel -> parcel.amount() * popularShare(parcel))
				.sum();
			for (Parcel parcel : parcels) {
				if (parcel.hot()) {
					ask(sharder, owners.get((int) (hotPlace * owners.size())), parcel);
					continue;
				}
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
				shard.next(Role.REPLICA).stream()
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
			List<Station> copies = new ArrayList<>();
			for (Station copy : owner.next(Role.REPLICA)) {
				if (parcel.kind() != Kind.WRITE && sharder.next.contains(copy) && isUp(copy, second)) {
					copies.add(copy);
				}
			}
			List<Station> asked = copies.isEmpty() ? List.of(owner) : copies;
			for (Station next : asked) {
				Parcel part = parcel.with(parcel.amount() / asked.size(), parcel.delayMs());
				if (part.amount() > 0) {
					hand(sharder, next, part);
				}
			}
			return asked;
		}

		/** Hands requests to the first kind of component behind this one that can take them. */
		private List<Station> send(Station station, Parcel parcel) {
			for (Role role : station.spec.role().asks(parcel.kind())) {
				// A replica or an index that is down refuses at once, so the server asks elsewhere straight away.
				List<Station> open = role == Role.REPLICA || role.isIndex() ? up(station.next(role)) : station.next(role);
				if (parcel.hot() && role == Role.DATABASE && open.size() > 1) {
					open = List.of(open.get((int) (hotPlace * open.size()))); // only one of them has the record
				}
				for (Station next : open) {
					hand(station, next, parcel.with(parcel.amount() / open.size(), parcel.delayMs()));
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
			// A health check that works looks more often than the balancer itself.
			int lastLooked = second - up(balancer.next(Role.CHECKER)).stream()
				.mapToInt(checker -> checker.spec.healthCheckSeconds())
				.min()
				.orElse(balancer.spec.healthCheckSeconds());
			List<Station> open = up(balancer.takers, lastLooked);
			if (open.isEmpty()) {
				if (!parcels.isEmpty()) {
					balancer.failAll(parcels);
				}
				return;
			}
			for (Station next : open) {
				for (Parcel parcel : parcels) {
					next.inbox.add(parcel.with(parcel.amount() / open.size(), parcel.delayMs()));
				}
			}
		}

		private List<Station> up(List<Station> some) {
			return up(some, second);
		}

		/** Usually that is all of them, and then there is no need for another list. */
		private static List<Station> up(List<Station> some, int second) {
			for (Station each : some) {
				if (!isUp(each, second)) {
					return some.stream().filter(station -> isUp(station, second)).toList();
				}
			}
			return some;
		}

		private static boolean isUp(Station station, int second) {
			return station.wasUp(second);
		}

		/** Finds out what is up this second, and which of two databases is asked. */
		private void look() {
			boolean outage = problem.failures().stream().anyMatch(failure -> failure.effect() == Effect.OUTAGE && active(failure, second));
			// What hits a database hits the one that does its work by now.
			targets.replaceAll((failure, station) -> failure.from() == second ? inCharge.getOrDefault(station, station) : station);
			for (Station station : stations) {
				station.note(second, !(outage && station.spec.role().isInFirstRegion()) && !isHit(station, Effect.KILL, second));
			}
			inCharge.replaceAll((main, now) -> {
				Station other = now == main ? standbys.get(main) : main;
				if (!reachable(other, second)) {
					return now;
				}
				for (int since = 0; since <= standbys.get(main).spec.healthCheckSeconds(); since++) {
					if (reachable(now, second - since)) {
						return now;
					}
				}
				return other;
			});
			for (Station station : problem.extras().needs().isEmpty() ? List.<Station>of() : stations) {
				String needed = problem.extras().needs().get(station.spec.type());
				List<Station> all = needed == null ? List.of() : stations.stream().filter(each -> each.spec.type().equals(needed)).toList();
				if (!all.isEmpty() && all.stream().noneMatch(each -> isUp(inCharge.getOrDefault(each, each), second))
						&& station.next(Role.KEEPER).stream().noneMatch(keeper -> isUp(keeper, second))) {
					station.note(second, false);
				}
			}
			long lost = keyStores.stream().filter(store -> !isUp(store, second) && Boolean.TRUE.equals(store.spec.special().forgets())).count();
			if (lost > 0) {
				known = StrictMath.min(known, 1 - (double) lost / keyStores.size());
			}
		}

		/** A database that is cut off is up, but its standby cannot tell the difference. */
		private boolean reachable(Station station, int second) {
			return isUp(station, second) && !isCutOff(station, second);
		}

		private boolean isCutOff(Station station, int second) {
			return isHit(station, Effect.CUT, second);
		}

		private boolean isHit(Station station, Effect effect, int second) {
			for (Map.Entry<Failure, Station> hit : targets.entrySet()) {
				if (hit.getValue() == station && hit.getKey().effect() == effect && active(hit.getKey(), second)) {
					return true;
				}
			}
			return false;
		}

		/** Gives this to a component, or to the one that stands in for it. A database that is cut off still gets some of it. */
		private void hand(Station from, Station next, Parcel parcel) {
			Station now = inCharge.getOrDefault(next, next);
			double still = now == next || !isCutOff(next, second) ? 0 : balance.failover().reaches();
			for (Station taker : still == 0 ? List.of(now) : List.of(now, next)) {
				Parcel part = still == 0 ? parcel : split(parcel, taker == next ? still : 1 - still, 0);
				taker.inbox.add(part);
				from.noteAsked(taker, part.requests());
			}
		}

		/** Copies what the other database of the two got. */
		private void catchUp(Station main, Station station, boolean up, double slowBy) {
			Station now = inCharge.get(main);
			if (now != null && now != station) {
				station.copy(up && reachable(now, second) && reachable(station, second) ? standbys.get(main).spec.copyPerSecond() / slowBy : 0);
			}
			if (station.apart() > 0 && !isCutOff(main, second) && !isCutOff(station, second)) {
				station.addApart(-balance.failover().repairPerSecond());
			}
		}

		/**
		 * @param main the one that replicas, indexes and the standby are connected to
		 * @param station the one that does the work this second: that one, or its standby
		 */
		private void database(Station main, Station station, boolean up, double slowBy) {
			Station standby = standbys.get(main);
			Station other = standby == null ? null : station == main ? standby : main;
			boolean cutOff = isCutOff(station, second);
			boolean waits = other != null && standby.spec.waitsForCopy();
			List<Parcel> refused = new ArrayList<>();
			if (cutOff) {
				if (inCharge.getOrDefault(main, main) == station) {
					// Nobody has taken over yet, so whoever cannot reach it gets no answer.
					station.inbox.forEach(parcel -> refused.add(split(parcel, 1 - balance.failover().reaches(), 0)));
					station.inbox.replaceAll(parcel -> split(parcel, balance.failover().reaches(), 0));
				}
				if (waits) {
					// It cannot ask the other one, so it takes no writes that only it would have.
					station.inbox.stream().filter(parcel -> parcel.kind() == Kind.WRITE).forEach(refused::add);
					station.inbox.removeIf(parcel -> parcel.kind() == Kind.WRITE);
				}
			}
			catchUp(main, station, up, slowBy);
			List<Parcel> through = new ArrayList<>(station.serve(up, slowBy, balance));
			if (!refused.isEmpty()) {
				station.failAll(refused);
			}
			double writes = 0;
			for (Parcel parcel : through) {
				writes += parcel.kind() == Kind.WRITE ? parcel.amount() : 0;
			}
			if (cutOff && other != null && inCharge.get(main) == other) {
				// Both take writes now, and neither hears of the other's.
				other.addApart(writes);
			}
			else if (other != null && !(waits && reachable(other, second))) {
				other.addChanges(writes);
			}
			if (waits && !cutOff && reachable(other, second)) {
				through.replaceAll(parcel -> parcel.kind() == Kind.WRITE ? split(parcel, 1, other.spec.delayMs()) : parcel);
			}

			List<Parcel> done = through;
			if (problem.uniqueIds()) {
				// Whether these keep their id is only known once every database has had its turn.
				saved.put(station, through.stream().filter(parcel -> parcel.kind() == Kind.WRITE).toList());
				done = through.stream().filter(parcel -> parcel.kind() != Kind.WRITE).toList();
			}
			double lost = lostAnswers();
			if (lost > 0) {
				done = new ArrayList<>();
				for (Parcel parcel : through) {
					if (parcel.done()) {
						repeated.add(parcel);
						continue;
					}
					boolean mayGetLost = parcel.kind() == Kind.WRITE;
					unheard += mayGetLost ? parcel.requests() * lost : 0;
					done.add(mayGetLost ? split(parcel, 1 - lost, 0) : parcel);
				}
			}
			answer(done, StrictMath.max(astray.get(main) + (switched ? missing(station) : 0), unknown(main, station, writes)));
			for (Station copy : main.next) {
				if (copy.spec.role().copiesDatabase()) {
					double each = copy.spec.role() == Role.FEED ? followers(copy) : 1;
					for (Parcel parcel : through) {
						if (parcel.kind() == Kind.WRITE) {
							copy.addChanges(parcel.amount() * each);
						}
					}
				}
			}
		}

		/** Share of reads that ask for something this database lost sight of, or has not copied yet. */
		private double unknown(Station main, Station station, double writes) {
			if (standbys.get(main) == null) {
				return 0;
			}
			if (station.behind() / standbys.get(main).spec.copyPerSecond() > problem.maxLagSeconds()) {
				return 1;
			}
			return station.apart() == 0 || isCutOff(main, second) ? 0
					: StrictMath.min(1, station.apart() / (writes * balance.failover().recentSeconds()));
		}

		/** Keeps the first region busy with what has to go there, and shares the rest with the other regions that run. */
		private void route(Station router, List<Parcel> parcels) {
			int looked = second - router.spec.healthCheckSeconds();
			List<Station> first = router.next.stream().filter(next -> next.spec.role() != Role.REGION).toList();
			boolean gone = first.stream().noneMatch(next -> isUp(next, looked));
			List<Station> regions = router.next(Role.REGION).stream()
				.filter(region -> isUp(region, looked))
				.filter(region -> region.spec.healthCheckSeconds() == 0
						|| gone && first.stream().noneMatch(next -> isUp(next, looked - region.spec.healthCheckSeconds())))
				.toList();
			for (Parcel parcel : parcels) {
				boolean anywhere = parcel.kind() != Kind.WRITE && parcel.kind() != Kind.TASK;
				double away = regions.isEmpty() ? 0 : gone ? 1 : anywhere ? (double) regions.size() / (regions.size() + 1) : 0;
				for (Station region : regions) {
					if (away > 0) {
						Parcel part = split(parcel, away / regions.size(), 0);
						region.inbox.add(part);
						router.noteAsked(region, part.requests());
					}
				}
				if (away < 1) {
					send(router, split(parcel, 1 - away, 0));
				}
			}
		}

		/** Autoscalers look at the servers behind the same load balancers. */
		private void scale() {
			for (Station scaler : grouped.keySet()) {
				if (!isUp(scaler, second) || scaler.spec.special().scaling().signal() == Signal.CLOCK) {
					continue;
				}
				List<Station> servers = grouped.get(scaler);
				double busy = servers.stream()
					.filter(server -> isUp(server, second))
					.mapToDouble(server -> server.busy(scaler.spec.special().scaling().signal(), slowBy(server)))
					.average()
					.orElse(0);
				scaler.scale(busy, second, balance.scaling());
				servers.forEach(server -> server.grow(scaler.size()));
			}
		}

		private boolean isScaled(Station server) {
			for (List<Station> servers : grouped.values()) {
				if (servers.contains(server)) {
					return true;
				}
			}
			return false;
		}

		private double busiestBehind(Station station) {
			List<Station> reached = new ArrayList<>(station.next);
			double busiest = 0;
			for (int i = 0; i < reached.size(); i++) {
				Station each = reached.get(i);
				// What only waits in a queue keeps nobody busy.
				busiest = each.spec.role() == Role.QUEUE ? busiest : StrictMath.max(busiest, each.report().load());
				each.next.stream().filter(next -> !reached.contains(next) && next.spec.role() != Role.WORKER).forEach(reached::add);
			}
			return busiest;
		}

		/** In how many feeds each write of this second has to appear, on average. */
		private double followers(Station feed) {
			Integer most = feed.spec.special() == null ? null : feed.spec.special().mostFollowers();
			double all = 0;
			double appearing = 0;
			for (Flow flow : problem.flows()) {
				if (flow.kind() == Kind.WRITE && second >= flow.from() && second < flow.to()) {
					all += flow.perSecond();
					appearing += flow.followers() == null || most != null && flow.followers() > most ? 0 : flow.perSecond() * flow.followers();
				}
			}
			return all == 0 ? 0 : appearing / all;
		}

		private double lostAnswers() {
			double lost = problem.extras().lostAnswers();
			for (Failure failure : problem.failures()) {
				lost += failure.effect() == Effect.LOSS && active(failure, second) ? failure.slowBy() : 0;
			}
			return lost;
		}

		private double hotKeyShare() {
			return problem.failures()
				.stream()
				.filter(failure -> failure.effect() == Effect.HOT_KEY && active(failure, second))
				.mapToDouble(Failure::slowBy)
				.sum();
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
