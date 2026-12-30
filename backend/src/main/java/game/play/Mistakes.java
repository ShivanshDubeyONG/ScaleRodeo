package game.play;

import java.util.Collections;
import java.util.List;

import game.engine.Balance;
import game.search.Review.Reason;

/**
 * What keeps going wrong in a player's latest matches.
 *
 * @param matches how many it looked at, also those where nothing went wrong
 * @param fewest how many it needs to say anything
 * @param most null if there are too few matches, or nothing showed up often enough
 */
record Mistakes(int matches, int fewest, Pattern most) {

	/** @param type of the component to blame, null if none was */
	record Pattern(Reason reason, String type, int times) {
	}

	/** @param latestFirst if two show up equally often, the one that did so last counts */
	static Mistakes of(List<Mistake> latestFirst, Balance.Mistakes rules) {
		Pattern most = null;
		if (latestFirst.size() >= rules.fewest()) {
			for (Mistake mistake : latestFirst) {
				int times = Collections.frequency(latestFirst, mistake);
				if (!mistake.isNone() && times >= rules.repeats() && (most == null || times > most.times())) {
					most = new Pattern(Reason.valueOf(mistake.bottleneck()), mistake.type(), times);
				}
			}
		}
		return new Mistakes(latestFirst.size(), rules.fewest(), most);
	}
}
