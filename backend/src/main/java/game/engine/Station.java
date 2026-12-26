package game.engine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import game.engine.Problem.Kind;
import game.engine.Result.ComponentSecond;
import game.engine.Result.State;

/** One component while a run is in progress. Holds what carries over from one second to the next. */
final class Station {

	/** Requests of one kind moving together. {@code delayMs} is what they have spent so far. */
	record Parcel(Kind kind, double amount, double delayMs) {
	}

	final String id;

	final Component spec;

	final List<Station> next = new ArrayList<>();

	/** Arrivals for the current second. */
	List<Parcel> inbox = new ArrayList<>();

	private List<Parcel> line = new ArrayList<>();

	/** How long the components behind this one took to answer in the previous second. */
	private double waitingOnOthersMs = 0;

	/** How long a call to this component took this second, counting a timed-out call at the full timeout. */
	private double answerMs = 0;

	private final double[] failed = new double[Kind.values().length];

	private ComponentSecond report;

	Station(String id, Component spec) {
		this.id = id;
		this.spec = spec;
	}

	/** Serves one second of traffic and returns what got through. Waiting work and arrivals share capacity evenly. */
	List<Parcel> serve(boolean up, double slowBy, Balance balance) {
		double received = total(inbox);
		double alreadyWaiting = total(line);
		List<Parcel> work = new ArrayList<>(line);
		work.addAll(inbox);
		inbox = new ArrayList<>();
		line = new ArrayList<>();
		Arrays.fill(failed, 0);

		if (!up) {
			// Connections are refused at once, so callers are not held up.
			work.forEach(this::fail);
			answerMs = 0;
			report = new ComponentSecond(id, spec.type(), received, 0, 0, 0, total(work), 0, State.DOWN);
			return List.of();
		}

		double ownDelay = spec.delayMs() * slowBy;
		double capacity = spec.capacity() / slowBy;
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
		double delay = ownDelay / (1 - StrictMath.min(load, balance.slowestAt())) + lineMs;

		List<Parcel> through = new ArrayList<>();
		for (Kind kind : Kind.values()) {
			List<Parcel> sameKind = work.stream().filter(parcel -> parcel.kind() == kind).toList();
			double amount = total(sameKind);
			if (amount == 0) {
				continue;
			}
			double delaySoFar = 0;
			for (Parcel parcel : sameKind) {
				delaySoFar += parcel.amount() * parcel.delayMs() / amount;
				through.add(new Parcel(kind, parcel.amount() * served / inFront, parcel.delayMs() + delay));
			}
			if (canWait > 0) {
				line.add(new Parcel(kind, amount * canWait / inFront, delaySoFar));
			}
			failed[kind.ordinal()] += amount * timedOut / inFront;
		}

		answerMs = inFront == 0 ? ownDelay : (served * delay + timedOut * balance.timeoutMs()) / (served + timedOut);
		State state = load >= balance.strugglingAt() ? State.STRUGGLING : load >= balance.busyAt() ? State.BUSY : State.IDLE;
		report = new ComponentSecond(id, spec.type(), received, capacity, load, delay, timedOut, canWait, state);
		return through;
	}

	/** For a load balancer with no healthy server left to send to. */
	void failAll(List<Parcel> parcels) {
		parcels.forEach(this::fail);
		report = new ComponentSecond(id, spec.type(), report.received(), report.capacity(), report.load(),
				report.delayMs(), report.errors() + total(parcels), report.waiting(), State.STRUGGLING);
	}

	void noteAnswersFromNext() {
		if (!next.isEmpty()) {
			waitingOnOthersMs = 0;
			next.forEach(station -> waitingOnOthersMs += station.answerMs / next.size());
		}
	}

	double failed(Kind kind) {
		return failed[kind.ordinal()];
	}

	ComponentSecond report() {
		return report;
	}

	private void fail(Parcel parcel) {
		failed[parcel.kind().ordinal()] += parcel.amount();
	}

	static double total(List<Parcel> parcels) {
		double total = 0;
		for (Parcel parcel : parcels) {
			total += parcel.amount();
		}
		return total;
	}
}
