package game.engine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import game.engine.Problem.Kind;
import game.engine.Problem.Popular;
import game.engine.Result.ComponentSecond;
import game.engine.Result.State;

/** One component while a run is in progress. Holds what carries over from one second to the next. */
final class Station {

	/** Requests of one kind moving together. {@code delayMs} is what they have spent so far. */
	record Parcel(Kind kind, double amount, double delayMs) {
	}

	/** Reads that a server tries a cache for. What the cache misses goes back to that server. */
	record Lookup(Station server, Parcel parcel) {
	}

	private record Asked(Station station, double amount) {
	}

	final String id;

	final Component spec;

	final List<Station> next = new ArrayList<>();

	/** Arrivals for the current second. */
	List<Parcel> inbox = new ArrayList<>();

	/** Arrivals for the current second, for a cache. */
	List<Lookup> lookups = new ArrayList<>();

	private final Popular popular;

	private final double[] work = new double[Kind.values().length];

	private List<Parcel> line = new ArrayList<>();

	/** How long the components behind this one took to answer in the previous second. */
	private double waitingOnOthersMs = 0;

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

	/** Writes a replica has not copied yet, and the capacity that copying takes this second. */
	private double behind = 0;

	private double copying = 0;

	private final double[] failed = new double[Kind.values().length];

	private ComponentSecond report;

	Station(String id, Component spec, Problem problem) {
		this.id = id;
		this.spec = spec;
		this.popular = problem.popular().get(spec.role() == Role.CDN ? Kind.STATIC : Kind.READ);
		for (Kind kind : Kind.values()) {
			work[kind.ordinal()] = spec.work().getOrDefault(kind, 1.0);
		}
		if (spec.role() == Role.DATABASE || spec.role() == Role.REPLICA) {
			work[Kind.READ.ordinal()] *= problem.queriesPerRead();
		}
	}

	/** Once it is known what is behind it: a server that can hand this work on does not do the heavy part itself. */
	void handOnWork() {
		for (Kind kind : spec.work().keySet()) {
			if (next.stream().anyMatch(station -> spec.role().asks(kind).contains(station.spec.role()))) {
				work[kind.ordinal()] = 1;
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
		Arrays.fill(failed, 0);

		if (!up) {
			// Connections are refused at once, so callers are not held up.
			all.forEach(this::fail);
			answerMs = 0;
			servedShare = 0;
			passed = 0;
			held = 0;
			report(received, 0, 0, 0, work(all), 0, State.DOWN);
			return List.of();
		}

		double ownDelay = spec.delayMs() * slowBy;
		double capacity = spec.capacity() / slowBy - copying;
		if (spec.slots() > 0) {
			// A slot is held until the next component answers, so slow answers leave fewer slots per second.
			capacity = StrictMath.min(capacity, spec.slots() * 1000 / (ownDelay + waitingOnOthersMs));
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

		List<Parcel> through = new ArrayList<>();
		for (Kind kind : Kind.values()) {
			List<Parcel> sameKind = all.stream().filter(parcel -> parcel.kind() == kind).toList();
			double amount = total(sameKind);
			if (amount == 0) {
				continue;
			}
			// Bigger work takes longer. The queries behind one read run side by side, so those do not.
			double heavier = spec.work().containsKey(kind) ? work[kind.ordinal()] : 1;
			double kindDelay = workMs * heavier + lineMs;
			double delaySoFar = 0;
			for (Parcel parcel : sameKind) {
				delaySoFar += parcel.amount() * parcel.delayMs() / amount;
				through.add(new Parcel(kind, parcel.amount() * served / inFront, parcel.delayMs() + kindDelay));
			}
			if (canWait > 0) {
				line.add(new Parcel(kind, amount * canWait / inFront, delaySoFar));
			}
			failed[kind.ordinal()] += amount * timedOut / inFront;
		}

		answerMs = inFront == 0 ? ownDelay : (served * delay + timedOut * balance.timeoutMs()) / (served + timedOut);
		servedShare = inFront == 0 ? 1 : served / inFront;
		passed = work(through);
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

	/** Takes tasks while it has room and drops the rest. A task counts as answered once it is in the queue. */
	List<Parcel> accept(boolean up, double slowBy, Balance balance) {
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
		Arrays.fill(failed, 0);
		failed[Kind.TASK.ordinal()] = received - taken;
		inbox = new ArrayList<>();
		held += taken;
		report(received, capacity, held / spec.holds(), answerMs, received - taken, held,
				up ? balance.state(held / spec.holds()) : State.DOWN);
		return through;
	}

	/** Workers fetch tasks at their own pace, so only a queue with nothing in it leaves them idle. */
	void handOut(List<Station> workers, List<Double> perSecond, Balance balance) {
		double wanted = 0;
		for (double rate : perSecond) {
			wanted += rate;
		}
		double given = StrictMath.min(held, wanted);
		if (given == 0) {
			return;
		}
		for (int i = 0; i < workers.size(); i++) {
			workers.get(i).inbox.add(new Parcel(Kind.TASK, given * perSecond.get(i) / wanted, 0));
		}
		held -= given;
		report(report.received(), report.capacity(), held / spec.holds(), report.delayMs(), report.errors(), held,
				balance.state(held / spec.holds()));
	}

	/** Copies what it can of the writes it has not caught up with, before it answers any reads. */
	void copy(boolean up, double slowBy) {
		copying = up ? StrictMath.min(behind, spec.copyPerSecond() / slowBy) : 0;
		behind -= copying;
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

	/** Share of the popular items that a cache or CDN has. */
	double warmth() {
		return popular == null ? 0 : held / popular.items();
	}

	void noteHits(double hitShare) {
		report = new ComponentSecond(id, spec.type(), report.received(), report.capacity(), report.load(),
				report.delayMs(), report.errors(), report.waiting(), report.received() == 0 ? null : hitShare, null,
				report.state());
	}

	void noteFetched(List<Station> from, double amount) {
		from.forEach(station -> fetched.add(new Asked(station, amount / from.size())));
	}

	/** Keeps the popular items it had to fetch, if they arrived. Several requests may have fetched the same one. */
	void keepWhatWasFetched() {
		double arrived = 0;
		for (Asked fetch : fetched) {
			arrived += fetch.amount() * fetch.station().servedShare;
		}
		fetched.clear();
		double missing = popular == null ? 0 : popular.items() - held;
		if (arrived > 0 && missing > 0) {
			held = StrictMath.min(spec.holds(), held + missing * (1 - StrictMath.exp(-arrived / missing)));
		}
	}

	/** For requests that got this far and have nowhere to go. */
	void failAll(List<Parcel> parcels) {
		parcels.forEach(this::fail);
		report = new ComponentSecond(id, spec.type(), report.received(), report.capacity(), report.load(),
				report.delayMs(), report.errors() + work(parcels), report.waiting(), report.hitShare(),
				report.behindSeconds(), State.STRUGGLING);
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
			next.forEach(station -> waitingOnOthersMs += station.answerMs / next.size());
			return;
		}
		for (Station station : next) {
			double amount = 0;
			for (Asked call : asked) {
				amount += call.station() == station ? call.amount() : 0;
			}
			waitingOnOthersMs += station.answerMs * (amount / passed);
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
				spec.role() == Role.REPLICA ? behindSeconds() : null, state);
	}

	private void fail(Parcel parcel) {
		failed[parcel.kind().ordinal()] += parcel.amount();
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
