package game.problem;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import game.engine.Design;
import game.engine.Problem;
import game.engine.Problem.Extras;
import game.engine.Problem.Failure;
import game.engine.Problem.Flow;
import game.engine.Problem.Kind;
import game.engine.Problem.Move;
import game.engine.Problem.Popular;

/**
 * One problem file. Hidden flows, failures and reference designs must never reach the browser, so this record is never
 * sent as it is.
 *
 * @param chapter for a Ranked case, the arena it belongs to
 * @param needsAccount whether a guest is asked to sign in first
 * @param flows traffic the player is told about
 * @param hiddenFlows extra traffic that only the final test adds
 * @param pool null in a file. After {@link #offering}, everything that was on offer before
 * @param limits most of a component type this level allows, for types it limits
 * @param move records that change databases during the test, null in most levels
 * @param uniqueIds whether every record needs an id no other record has, null in levels that are not about that
 * @param extras rules that only a few levels have, null in the others
 * @param simplified how the level differs from its source
 */
public record Level(String id, int number, int chapter, boolean needsAccount, String title, String story, String goal, int seconds, double trafficVariation,
		long seed, List<Flow> flows, List<Flow> hiddenFlows, Map<Kind, Popular> popular, double queriesPerRead,
		double queriesPerWrite, double distanceMs, double maxLagSeconds, int maxWaitSeconds, int fairWithinSeconds, List<Failure> failures, double delayLimitMs, double target, int budget,
		int goodCost, List<String> offered, Map<String, Integer> limits, Move move, Boolean uniqueIds, Extras extras, Design startingDesign, Source source,
		String lesson, String simplified, List<Reference> referenceDesigns, List<String> pool) {

	public record Source(String title, String url) {
	}

	public record Reference(String name, Design design) {
	}

	/** The same case, with only these components to build with. */
	public Level offering(List<String> types) {
		return new Level(id, number, chapter, needsAccount, title, story, goal, seconds, trafficVariation, seed, flows, hiddenFlows, popular, queriesPerRead,
				queriesPerWrite, distanceMs, maxLagSeconds, maxWaitSeconds, fairWithinSeconds, failures, delayLimitMs, target, budget, goodCost, types,
				limits, move, uniqueIds, extras, startingDesign, source, lesson, simplified, referenceDesigns, pool == null ? offered : pool);
	}

	/** Only what the player has been told, for test runs. */
	public Problem known() {
		return problem(flows, List.of());
	}

	/** The final test, with the hidden parts. */
	public Problem complete() {
		return problem(Stream.concat(flows.stream(), hiddenFlows.stream()).toList(), failures);
	}

	private Problem problem(List<Flow> traffic, List<Failure> built) {
		return new Problem(seconds, traffic, trafficVariation, popular, queriesPerRead, queriesPerWrite, distanceMs,
				maxLagSeconds, maxWaitSeconds, fairWithinSeconds, built, delayLimitMs, target, budget, goodCost, offered, limits, move,
				Boolean.TRUE.equals(uniqueIds), pool == null ? offered : pool, extras == null ? Extras.NONE : extras);
	}
}
