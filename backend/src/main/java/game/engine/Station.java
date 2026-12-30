package game.engine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import game.engine.Problem.Kind;
import game.engine.Problem.Popular;
import game.engine.Result.ComponentSecond;
import game.engine.Result.Line;
import game.engine.Result.State;

/** One component while a run is in progress. Holds what carries over from one second to the next. */
final class Station {

	/**
	 * Requests of one kind moving together. {@code delayMs} is what they have spent so far.
	 *
	 * @param each how many users' requests each of these answers, over 1 where requests for the same thing were combined
	 * @param popular share that asks for popular items, null for the share the problem gives
	 * @param withId share of these writes that bring an id from an ID generator
	 * @param hot whether all of these ask for the same record
	 * @param done whether these writes have been done before, and only the answer never arrived
	 */
	record Parcel(Kind kind, double amount, double delayMs, Integer callers, double each, Double popular, double withId, boolean hot, boolean done) {

		Parcel(Kind kind, double amount, double delayMs, Integer callers, double each, Double popular, double withId, boolean hot) {
			this(kind, amount, delayMs, callers, each, popular, withId, hot, false);
		}

		Parcel(Kind kind, double amount, double delayMs, Integer callers) {
			this(kind, amount, delayMs, callers, 1, null, 0, false);
		}

		Parcel(Kind kind, double amount, double delayMs) {
			this(kind, amount, delayMs, null);
		}

		/** The same requests, but this many and this late. */
		Parcel with(double amount, double delayMs) {
			return new Parcel(kind, amount, delayMs, null, each, popular, withId, hot, done);
		}

		/** Whether these are kept apart from others of their kind. */
		boolean isApart() {
			return hot || done;
		}

		/** The same users, waiting for fewer requests. */
		Parcel combined(double fewer) {
			return new Parcel(kind, fewer, delayMs, null, requests() / fewer, 1.0, withId, hot, done);
		}

		/** The same requests, each with an id nobody else has. */
		Parcel numbered() {
			return new Parcel(kind, amount, delayMs, null, each, popular, 1, hot, done);
		}

		double requests() {
			return amount * each;
		}
	}

	/** Reads that a server tries a cache for, or writes that need an id. What comes back goes on from that server. */
	record Lookup(Station server, Parcel parcel) {
	}

	private record Asked(Station station, double amount) {
	}

	final String id;

	final Component spec;

	/** Everything behind it. The shape of a design never changes during a run, so what is asked every second is looked up here. */
	final List<Station> next = new ArrayList<>();

	private final Map<Role, List<Station>> nextByRole = new EnumMap<>(Role.class);

	/** Those of them that can take requests. */
	final List<Station> takers = new ArrayList<>();

	/** Arrivals for the current second. */
	List<Parcel> inbox = new ArrayList<>();

	/** Arrivals for the current second, for a cache or an ID generator. */
	List<Lookup> lookups = new ArrayList<>();

	private final Popular popular;

	private static final Kind[] KINDS = Kind.values();

	private final double[] work = new double[KINDS.length];

	/** How much longer one request of a kind takes than a plain one. The queries behind one read run side by side, so those do not count. */
	private final double[] heavier = new double[KINDS.length];

	private List<Parcel> line = new ArrayList<>();

	/** How long the components behind this one took to answer in the previous second. */
	private double waitingOnOthersMs = 0;

	/** What the network adds to that. */
	private final double networkMs;

	/** How long a call to this component took this second, counting a timed-out call at the full timeout. */
	private double answerMs = 0;

	/** Share of this second's work that got served. */
	private double servedShare = 1;

	/** Work that got through this second, and who had to be asked for it. */
	private double passed;

	private final List<Asked> asked = new ArrayList<>();

	/** Popular items a cache or CDN did not have this second, and who it got them from. */
	private final List<Asked> fetched = new ArrayList<>();

	/** Items in a cache or CDN, or tasks in a queue. */
	private double held = 0;

	/** Records a replica or a new database has not copied yet, and the capacity that copying takes this second. */
	private double behind = 0;

	private double copying = 0;

	/** Seconds something may wait in {@link #waiting}, 0 for no limit. */
	private final int maxWait;

	/** How far ahead of its turn something may be let in, 0 if order does not matter. */
	private final int fairWithin;

	/** Who waits in a room, or in a queue where waiting has a limit. */
	private final WaitingLine waiting = new WaitingLine();

	private double gaveUp = 0;

	/** Whether a cache has the one record that a hot key is about, and whether it asked for it this second. */
	private boolean hotHeld;

	private final List<Station> hotFrom = new ArrayList<>();

	/** Share of requests a circuit breaker lets through. */
	private double open = 1;

	/** Ids handed out so far. */
	private double counted = 0;

	/** Turned away on purpose this second. */
	private double limited = 0;

	private final double[] failed = new double[KINDS.length];

	/** Failed writes that had been done before. */
	private double failedAgain = 0;

	/** How many servers this one counts for, or what an autoscaler wants that to be. */
	private double size = 1;

	/** What an autoscaler has ordered, and the second it is ready. 0 for nothing. */
	private double ordered = 0;

	private int readyAt = 0;

	/** Most requests load shedding lets through in the next second. */
	private double room = Double.MAX_VALUE;

	/** Writes that it does not have, because another database took them while they could not reach each other. */
	private double apart = 0;

	/** Whether it was up, for every second so far. */
	private final boolean[] up;

	private ComponentSecond report;

	Station(String id, Component spec, Problem problem) {
		this.id = id;
		this.spec = spec;
		this.popular = problem.popular().get(spec.role() == Role.CDN ? Kind.STATIC : Kind.READ);
		this.up = new boolean[problem.seconds()];
		this.networkMs = problem.extras().networkMs();
		this.maxWait = problem.maxWaitSeconds();
		this.fairWithin = problem.fairWithinSeconds();
		for (Kind kind : KINDS) {
			work[kind.ordinal()] = heavier[kind.ordinal()] = spec.work().getOrDefault(kind, 1.0);
		}
		if (spec.role() == Role.DATABASE || spec.role() == Role.REPLICA) {
			work[Kind.READ.ordinal()] *= problem.queriesPerRead();
			work[Kind.WRITE.ordinal()] *= problem.queriesPerWrite();
		}
	}

	void connect(Station behind) {
		next.add(behind);
		nextByRole.computeIfAbsent(behind.spec.role(), role -> new ArrayList<>()).add(behind);
		if (!behind.spec.role().isHelper()) {
			takers.add(behind);
		}
	}

	List<Station> next(Role role) {
		List<Station> found = nextByRole.get(role);
		return found == null ? List.of() : found;
	}

	/** Once it is known what is behind it: a server that can hand this work on does not do the heavy part itself. */
	void handOnWork() {
		for (Kind kind : spec.work().keySet()) {
			if (next.stream().anyMatch(station -> spec.role().asks(kind).contains(station.spec.role()))) {
				work[kind.ordinal()] = heavier[kind.ordinal()] = 1;
			}
		}
	}

	/** Serves one second of traffic and returns what got through. Waiting work and arrivals share capacity evenly. */
	List<Parcel> serve(boolean up, double slowBy, Balance balance) {
		double received = work(inbox);
		double alreadyWaiting = work(line);
		List<Parcel> all = new ArrayList<>(line);
		all.addAll(inbox);
		inbox = new ArrayList<>();
		line = new ArrayList<>();
		asked.clear();
		forgetFailed();

		if (!up) {
			// Connections are refused at once, so callers are not held up.
			all.forEach(this::fail);
			answerMs = 0;
			servedShare = 0;
			passed = 0;
			held = 0;
			hotHeld = false;
			report(received, 0, 0, 0, work(all), 0, State.DOWN);
			return List.of();
		}

		double ownDelay = spec.delayMs() * slowBy;
		// Putting a post into a feed is tiny work, with a speed of its own.
		double capacity = spec.capacity() * size / slowBy - (spec.role() == Role.FEED ? 0 : copying);
		if (spec.slots() > 0) {
			// A slot is held until the next component answers, so slow answers leave fewer slots per second.
			capacity = StrictMath.min(capacity, spec.slots() * size * 1000 / (ownDelay + waitingOnOthersMs + networkMs));
		}

		double inFront = received + alreadyWaiting;
		double load = inFront / capacity;
		double served = StrictMath.min(inFront, capacity);
		double left = inFront - served;
		double canWait = StrictMath.min(left, capacity * balance.timeoutMs() / 1000);
		double timedOut = left - canWait;

		double lineMs = StrictMath.min(alreadyWaiting / capacity * 1000, balance.timeoutMs());
		double workMs = ownDelay / (1 - StrictMath.min(load, balance.slowestAt()));
		double delay = workMs + lineMs;

		// By kind, and once more for those kept apart.
		List<List<Parcel>> groups = new ArrayList<>(Collections.nCopies(2 * KINDS.length, List.of()));
		for (Parcel parcel : all) {
			int group = parcel.kind().ordinal() + (parcel.isApart() ? KINDS.length : 0);
			if (groups.get(group).isEmpty()) {
				groups.set(group, new ArrayList<>());
			}
			groups.get(group).add(parcel);
		}
		List<Parcel> through = new ArrayList<>(all.size());
		for (int i = 0; i < groups.size(); i++) {
			Kind kind = KINDS[i % KINDS.length];
			boolean separate = i >= KINDS.length;
			List<Parcel> sameKind = groups.get(i);
			double amount = total(sameKind);
			if (amount == 0) {
				continue;
			}
			double kindDelay = workMs * heavier[kind.ordinal()] + lineMs;
			double delaySoFar = 0;
			double requests = 0;
			double withoutId = 0;
			for (Parcel parcel : sameKind) {
				withoutId += parcel.amount() * (1 - parcel.withId()) / amount;
				delaySoFar += parcel.amount() * parcel.delayMs() / amount;
				requests += parcel.requests();
				through.add(parcel.with(parcel.amount() * served / inFront, parcel.delayMs() + kindDelay));
			}
			if (canWait > 0) {
				line.add(new Parcel(kind, amount * canWait / inFront, delaySoFar, null, requests / amount, null, 1 - withoutId,
						separate && kind == Kind.READ, separate && kind == Kind.WRITE));
			}
			double lost = amount * timedOut / inFront * (requests / amount);
			if (separate && kind == Kind.WRITE) {
				failedAgain += lost;
			}
			else {
				failed[kind.ordinal()] += lost;
			}
		}

		answerMs = inFront == 0 ? ownDelay : (served * delay + timedOut * balance.timeoutMs()) / (served + timedOut);
		servedShare = inFront == 0 ? 1 : served / inFront;
		passed = 0;
		for (Parcel parcel : through) {
			passed += parcel.requests() * work[parcel.kind().ordinal()];
		}
		report(received, capacity, load, delay, timedOut, canWait, balance.state(load));
		return through;
	}

	/**
	 * Tries a cache for everything in {@link #lookups}. It never fails a request: what it has no room to look up is a miss,
	 * and so is everything while it is down.
	 *
	 * @return share of lookups it could make, whether or not it had the item
	 */
	double lookUp(boolean up, double slowBy, Balance balance) {
		double received = 0;
		for (Lookup lookup : lookups) {
			received += lookup.parcel().amount();
		}
		if (!up) {
			held = 0;
			hotHeld = false;
			answerMs = 0;
			report(received, 0, 0, 0, 0, 0, State.DOWN);
			return 0;
		}
		double capacity = spec.capacity() / slowBy;
		double load = received / capacity;
		answerMs = spec.delayMs() * slowBy / (1 - StrictMath.min(load, balance.slowestAt()));
		report(received, capacity, load, answerMs, 0, 0, balance.state(load));
		return StrictMath.min(1, 1 / load);
	}

	/** Gives writes an id. What it has no room for fails. @return share of them that got one */
	double issue(boolean up, double slowBy, Balance balance) {
		forgetFailed();
		double share = lookUp(up, slowBy, balance);
		double wanted = report.received();
		counted += wanted * share;
		if (wanted > 0 && share < 1) {
			State state = report.state();
			failAll(lookups.stream().map(Lookup::parcel).map(p -> p.with(p.amount() * (1 - share), p.delayMs())).toList());
			report = new ComponentSecond(id, spec.type(), report.received(), report.capacity(), report.load(), report.delayMs(),
					report.errors(), 0, null, null, null, null, up ? State.STRUGGLING : state);
		}
		return share;
	}

	/** Ids handed out so far. */
	double counted() {
		return counted;
	}

	void count(double ids) {
		counted += ids;
	}

	void noteIds(Integer generator, double taken) {
		report = report.with(new Result.Ids(generator, counted, taken));
	}

	/**
	 * Takes tasks while it has room and drops the rest. A task counts as answered once it is in the queue, unless waiting
	 * has a limit: then it counts when a worker starts it.
	 */
	List<Parcel> accept(boolean up, double slowBy, int second, Balance balance) {
		double received = total(inbox);
		double capacity = up ? spec.capacity() / slowBy : 0;
		double taken = StrictMath.min(StrictMath.min(received, capacity), spec.holds() - held);
		answerMs = up ? spec.delayMs() * slowBy / (1 - StrictMath.min(received / capacity, balance.slowestAt())) : 0;
		List<Parcel> through = new ArrayList<>();
		if (taken > 0) {
			for (Parcel parcel : inbox) {
				through.add(new Parcel(parcel.kind(), parcel.amount() * taken / received, parcel.delayMs() + answerMs));
			}
		}
		forgetFailed();
		failed[Kind.TASK.ordinal()] = received - taken;
		inbox = new ArrayList<>();
		held += taken;
		report(received, capacity, held / spec.holds(), answerMs, received - taken, held,
				up ? balance.state(held / spec.holds()) : State.DOWN);
		if (maxWait > 0) {
			waiting.join(second, taken);
			held = waiting.total();
			noteLine(List.of(), second);
			return List.of();
		}
		return through;
	}

	/**
	 * Workers fetch tasks at their own pace, so only a queue with nothing in it leaves them idle.
	 *
	 * @return the tasks this answers, where waiting has a limit
	 */
	List<Parcel> handOut(List<Station> workers, List<Double> perSecond, int second, Balance balance) {
		double wanted = 0;
		for (double rate : perSecond) {
			wanted += rate;
		}
		double given = StrictMath.min(held, wanted);
		if (given == 0) {
			return List.of();
		}
		for (int i = 0; i < workers.size(); i++) {
			workers.get(i).inbox.add(new Parcel(Kind.TASK, given * perSecond.get(i) / wanted, 0));
		}
		held -= given;
		report(report.received(), report.capacity(), held / spec.holds(), report.delayMs(), report.errors(), held,
				balance.state(held / spec.holds()));
		if (maxWait == 0) {
			return List.of();
		}
		noteLine(waiting.take(given, true), second);
		held = waiting.total();
		return List.of(new Parcel(Kind.TASK, given, answerMs));
	}

	/** Turns away what single callers send beyond what each of them may. */
	void limit() {
		limited = 0;
		List<Parcel> kept = new ArrayList<>();
		for (Parcel parcel : inbox) {
			double most = parcel.callers() == null ? parcel.amount() : parcel.callers() * spec.admits();
			double through = StrictMath.min(parcel.amount(), most);
			limited += parcel.amount() - through;
			kept.add(parcel.with(through, parcel.delayMs()));
		}
		inbox = kept;
	}

	/** Shows what was limited, apart from what failed. */
	void noteLimited() {
		report = new ComponentSecond(id, spec.type(), report.received() + limited, report.capacity(), report.load(),
				report.delayMs(), report.errors(), report.waiting(), null, null, limited, null, report.state());
	}

	/** Joins the line of a checkout queue. Whoever does not fit is refused. */
	void join(Parcel parcel, int second) {
		double fits = StrictMath.min(parcel.amount(), spec.holds() - waiting.total());
		waiting.join(second, fits);
		if (fits < parcel.amount()) {
			failAll(List.of(new Parcel(parcel.kind(), parcel.amount() - fits, 0)));
		}
	}

	/** Lets in this second's share of the line. How long they waited is not part of their delay: it has its own limit. */
	List<Parcel> letIn(boolean up, double slowBy, int second, Balance balance) {
		List<WaitingLine.Group> taken = waiting.take(up ? spec.admits() / slowBy : 0, spec.inOrder());
		noteLine(taken, second);
		double amount = report.line().letIn();
		// Full means that whoever joins now would wait too long.
		double load = maxWait == 0 ? 0 : waiting.total() / (spec.admits() * maxWait);
		report = new ComponentSecond(id, spec.type(), report.received(), report.capacity(),
				StrictMath.max(report.load(), load), report.delayMs(), report.errors(), waiting.total(), null, null, null,
				report.line(), !up ? State.DOWN : report.errors() > 0 ? State.STRUGGLING
						: balance.state(StrictMath.max(report.load(), load)));
		return amount == 0 ? List.of() : List.of(new Parcel(Kind.WRITE, amount, report.delayMs()));
	}

	/** Whoever has waited as long as they may leaves. When the test ends, so does everyone who is still in line. */
	void giveUp(int second, boolean last, Balance balance) {
		gaveUp = maxWait == 0 && !last ? 0 : waiting.leave(last ? second : second - maxWait);
		if (gaveUp == 0) {
			return;
		}
		if (spec.role() == Role.QUEUE) {
			held = waiting.total();
		}
		Line line = report.line();
		report = new ComponentSecond(id, spec.type(), report.received(), report.capacity(), report.load(),
				report.delayMs(), report.errors() + gaveUp, waiting.total(), null, null, null,
				line == null ? new Line(0, 0, gaveUp, maxWait)
						: new Line(line.letIn(), line.outOfTurn(), gaveUp, line.longestSeconds()),
				report.state() == State.DOWN ? State.DOWN : State.STRUGGLING);
	}

	double gaveUp() {
		return gaveUp;
	}

	private void noteLine(List<WaitingLine.Group> taken, int second) {
		int oldest = waiting.oldest(second);
		double letIn = 0;
		double outOfTurn = 0;
		int since = oldest;
		for (WaitingLine.Group group : taken) {
			letIn += group.amount();
			outOfTurn += fairWithin > 0 && group.since() - oldest > fairWithin ? group.amount() : 0;
			since = StrictMath.min(since, group.since());
		}
		report = new ComponentSecond(id, spec.type(), report.received(), report.capacity(), report.load(),
				report.delayMs(), report.errors(), report.waiting(), null, null, null,
				new Line(letIn, outOfTurn, 0, second - since), report.state());
	}

	/** Copies what it can of the writes it has not caught up with, before it answers any reads. */
	void copy(boolean up, double slowBy) {
		copy(up ? spec.copyPerSecond() / slowBy : 0);
	}

	/** @return how much it copied */
	double copy(double most) {
		copying = StrictMath.min(behind, most);
		behind -= copying;
		return copying;
	}

	/** Reading records so that another database can copy them is work too. */
	void copyOut(double records) {
		copying = records;
	}

	double behind() {
		return behind;
	}

	void noteShard(Result.Shard shard) {
		report = report.with(shard);
	}

	/** Popular items changed, so the old copies are of no use. */
	void forget() {
		held = 0;
	}

	/** When the popular items it holds leave it, null for never. */
	Integer leavesEvery() {
		return popular == null ? null : popular.leavesEvery();
	}

	void addChanges(double writes) {
		behind += writes;
	}

	double behindSeconds() {
		return behind / spec.copyPerSecond();
	}

	/** Share of all requests that ask for a popular item. */
	double popularShare() {
		return popular == null ? 0 : popular.share();
	}

	/** Popular items it does not have. */
	double missing() {
		return popular == null ? 0 : popular.items() - held;
	}

	/** Share of the popular items that a cache or CDN has. */
	double warmth() {
		return popular == null ? 0 : held / popular.items();
	}

	void noteHits(double hitShare) {
		report = new ComponentSecond(id, spec.type(), report.received(), report.capacity(), report.load(),
				report.delayMs(), report.errors(), report.waiting(), report.received() == 0 ? null : hitShare, null, null, null,
				report.state());
	}

	void noteFetched(List<Station> from, double amount) {
		from.forEach(station -> fetched.add(new Asked(station, amount / from.size())));
	}

	/**
	 * Keeps the popular items it had to fetch, if they arrived. Several requests may have fetched the same one, unless it
	 * combines them.
	 */
	void keepWhatWasFetched() {
		double arrived = 0;
		for (Asked fetch : fetched) {
			arrived += fetch.amount() * fetch.station().servedShare;
		}
		fetched.clear();
		double missing = popular == null ? 0 : popular.items() - held;
		if (spec.combines()) {
			held = StrictMath.min(spec.holds(), held + StrictMath.min(arrived, missing));
		}
		else if (arrived > 0 && missing > 0) {
			held = StrictMath.min(spec.holds(), held + missing * (1 - StrictMath.exp(-arrived / missing)));
		}
	}

	boolean hasHot() {
		return hotHeld;
	}

	void noteHotFetched(List<Station> from) {
		hotFrom.addAll(from);
	}

	/** One answer is enough to have the record from then on. */
	void keepHot() {
		for (Station station : hotFrom) {
			hotHeld |= station.servedShare > 0;
		}
		hotFrom.clear();
	}

	double openShare() {
		return open;
	}

	/** Opens a circuit breaker if what it asks does badly, and otherwise closes it step by step. */
	void probe(double limitMs, Balance.Breaker rules) {
		double all = 0;
		double fine = 0;
		for (Asked call : asked) {
			all += call.amount();
			fine += call.amount() * call.station().fineShare(limitMs);
		}
		open = all > 0 && fine / all < rules.opensBelow() ? rules.tries() : StrictMath.min(1, open * rules.grows());
	}

	/** Share of calls that got an answer in time. Sharding only passes on what the databases behind it say. */
	private double fineShare(double limitMs) {
		if (spec.role() != Role.SHARDER || asked.isEmpty()) {
			return answerMs <= limitMs ? servedShare : 0;
		}
		double all = 0;
		double fine = 0;
		for (Asked call : asked) {
			all += call.amount();
			fine += call.amount() * call.station().fineShare(limitMs);
		}
		return servedShare * fine / all;
	}

	/** For requests that got this far and have nowhere to go. */
	void failAll(List<Parcel> parcels) {
		parcels.forEach(this::fail);
		report = new ComponentSecond(id, spec.type(), report.received(), report.capacity(), report.load(),
				report.delayMs(), report.errors() + work(parcels), report.waiting(), report.hitShare(),
				report.behindSeconds(), report.limited(), report.line(), State.STRUGGLING);
	}

	void noteAsked(Station station, double amount) {
		asked.add(new Asked(station, amount));
	}

	void noteAnswersFromNext() {
		if (next.isEmpty()) {
			return;
		}
		waitingOnOthersMs = 0;
		if (passed == 0) {
			next.forEach(station -> waitingOnOthersMs += station.callMs() / next.size());
			return;
		}
		for (Station station : next) {
			double amount = 0;
			for (Asked call : asked) {
				amount += call.station() == station ? call.amount() : 0;
			}
			waitingOnOthersMs += station.callMs() * (amount / passed);
		}
		// A standby is asked in the place of the one it stands in for.
		for (Asked call : asked) {
			if (!next.contains(call.station())) {
				waitingOnOthersMs += call.station().callMs() * (call.amount() / passed);
			}
		}
	}

	/** What a caller waits for. Sharding and circuit breakers only pass on what those behind them say. */
	private double callMs() {
		if ((spec.role() != Role.SHARDER && spec.role() != Role.BREAKER) || passed == 0) {
			return answerMs;
		}
		double behindIt = 0;
		for (Asked call : asked) {
			behindIt += call.station().callMs() * (call.amount() / passed);
		}
		return answerMs + behindIt;
	}

	private void forgetFailed() {
		Arrays.fill(failed, 0);
		failedAgain = 0;
	}

	double failedAgain() {
		return failedAgain;
	}

	void note(int second, boolean isUp) {
		up[second] = isUp;
	}

	/** Before the test starts, everything is up. */
	boolean wasUp(int second) {
		return second < 0 || up[second];
	}

	double size() {
		return size;
	}

	void grow(double size) {
		this.size = size;
	}

	/** How busy it is, for an autoscaler. The CPU has nothing to do while a request only waits for an answer. */
	double busy(Component.Signal signal, double slowBy) {
		return signal == Component.Signal.CPU
				? StrictMath.min(report.load(), 1) * report.capacity() / (spec.capacity() * size / slowBy) : report.load();
	}

	/** Orders servers or gives some up. New ones take a while to start, and until then it orders no more. */
	void scale(double busy, int second, Balance.Scaling rules) {
		Component.Scaling limits = spec.special().scaling();
		if (ordered > 0) {
			if (second + 1 >= readyAt) {
				size = ordered;
				ordered = 0;
			}
			return;
		}
		double wanted = size * busy / rules.aims();
		if (busy > rules.growsAt() && size < limits.most()) {
			ordered = StrictMath.min(limits.most(), StrictMath.min(wanted, size * rules.mostAtOnce()));
			readyAt = second + 1 + limits.startSeconds();
		}
		else if (busy < rules.shrinksAt()) {
			size = StrictMath.max(limits.least(), StrictMath.max(wanted, size * rules.shrinksTo()));
		}
	}

	/** Lets through what there is room for, and the critical ones always. Counted in requests. */
	void shed(List<Kind> critical) {
		double must = 0;
		double may = 0;
		for (Parcel parcel : inbox) {
			if (critical.contains(parcel.kind())) {
				must += parcel.amount();
			}
			else {
				may += parcel.amount();
			}
		}
		double share = may == 0 ? 1 : StrictMath.min(1, StrictMath.max(0, room - must) / may);
		limited = may * (1 - share);
		inbox = new ArrayList<>(inbox.stream()
			.map(parcel -> critical.contains(parcel.kind()) ? parcel : parcel.with(parcel.amount() * share, parcel.delayMs()))
			.toList());
	}

	/** @param busiest load of the busiest component behind it */
	void findRoom(double busiest, Balance.Shedding rules) {
		double let = report.received() - limited;
		double fits = busiest == 0 ? Double.MAX_VALUE : let * rules.aims() / busiest;
		room = StrictMath.min(fits, room * rules.grows());
	}

	double apart() {
		return apart;
	}

	void addApart(double writes) {
		apart = StrictMath.max(0, apart + writes);
	}

	void noteSize(boolean scaled) {
		if (scaled || apart > 0) {
			report = report.with(scaled ? size : null, apart > 0 ? apart : null);
		}
	}

	double failed(Kind kind) {
		return failed[kind.ordinal()];
	}

	ComponentSecond report() {
		return report;
	}

	private void report(double received, double capacity, double load, double delayMs, double errors, double waiting,
			State state) {
		report = new ComponentSecond(id, spec.type(), received, capacity, load, delayMs, errors, waiting, null,
				spec.role().copiesDatabase() || spec.role() == Role.STANDBY ? behindSeconds() : null, null, null, state);
	}

	private void fail(Parcel parcel) {
		if (parcel.done()) {
			failedAgain += parcel.requests();
			return;
		}
		failed[parcel.kind().ordinal()] += parcel.requests();
	}

	private double work(List<Parcel> parcels) {
		double total = 0;
		for (Parcel parcel : parcels) {
			total += parcel.amount() * work[parcel.kind().ordinal()];
		}
		return total;
	}

	private static double total(List<Parcel> parcels) {
		double total = 0;
		for (Parcel parcel : parcels) {
			total += parcel.amount();
		}
		return total;
	}
}
