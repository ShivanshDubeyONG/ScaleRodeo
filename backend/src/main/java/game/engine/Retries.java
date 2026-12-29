package game.engine;

import java.util.List;

import game.engine.Component.Special;
import game.engine.Problem.Kind;

/** Requests that failed and come back later. */
final class Retries {

	private final double share;

	/** Null where apps simply try again a second later. */
	private final List<Integer> waits;

	private final boolean spread;

	/** By kind, then by how many times they have been back before, then by the second they arrive in. */
	private final double[][][] due;

	/**
	 * @param share how much of what fails comes back, where nothing paces it
	 * @param pacer what decides when apps try again, null if nothing does
	 */
	Retries(int seconds, double share, Special pacer) {
		this.share = share;
		this.waits = pacer == null ? null : pacer.retryAfter();
		this.spread = pacer != null && Boolean.TRUE.equals(pacer.spread());
		this.due = new double[Kind.values().length][waits == null ? 1 : waits.size()][seconds];
	}

	double due(Kind kind, int second) {
		double all = 0;
		for (double[] arriving : due[kind.ordinal()]) {
			all += arriving[second];
		}
		return all;
	}

	/** @param fresh requests that came for the first time this second. The failed ones are a mix of these and of retries */
	void failed(Kind kind, int second, double fresh, double amount) {
		if (waits == null) {
			add(kind, 0, second + 1, amount * share);
			return;
		}
		double all = fresh + due(kind, second);
		for (int tries = 0; tries < waits.size(); tries++) {
			double part = all == 0 ? (tries == 0 ? 1 : 0) : (tries == 0 ? fresh : due[kind.ordinal()][tries - 1][second]) / all;
			int wait = waits.get(tries);
			for (int later = spread ? 1 : wait; later <= wait; later++) {
				add(kind, tries, second + later, amount * part / (spread ? wait : 1));
			}
		}
	}

	private void add(Kind kind, int before, int second, double amount) {
		double[] arriving = due[kind.ordinal()][before];
		if (second < arriving.length) {
			arriving[second] += amount;
		}
	}
}
