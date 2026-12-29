package game.search;

import java.util.List;

import game.engine.Design;

/**
 * What a player learns from a final test.
 *
 * @param bottleneck null if every request was answered well
 * @param best the single change that helps most, null if none helps
 * @param stronger what repeating the best change leads to, null if none helps
 */
public record Review(Bottleneck bottleneck, List<Mark> marks, Step best, Stronger stronger) {

	public enum Reason {
		DOWN, OVERLOADED, SLOW, BEHIND, FAR, WAITED, UNFAIR, MISSING, ASTRAY, TAKEN, TWICE, SPLIT, OUTAGE
	}

	/**
	 * What cost the most requests.
	 *
	 * @param components ids of the components at fault, all of one type. Empty if it was the distance to the users, the loss
	 * of the whole region, or that nothing remembers what was done already
	 * @param requests failed, late, out of date, done twice or let in out of turn because of it
	 * @param allRequests all of those, whatever the cause
	 * @param worstSecond second that lost the most to it
	 * @param startedBy component that went down just before the worst of it began, null if none did
	 */
	public record Bottleneck(List<String> components, Reason reason, double requests, double allRequests, int worstSecond,
			String startedBy) {
	}

	public enum Grade {
		GREAT, GOOD, MISTAKE, BLUNDER
	}

	/**
	 * @param without score without this component, null if the design cannot run without it
	 * @param grade null if there is nothing to compare with
	 */
	public record Mark(String component, Integer without, Grade grade) {
	}

	public record Step(Change change, int before, int after) {
	}

	public record Stronger(List<Step> steps, Design design, int score, int cost) {
	}
}
