package game.play;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import game.engine.Component;
import game.engine.Components;
import game.engine.Design;
import game.engine.DesignCheck;
import game.engine.Engine;
import game.engine.Problem;
import game.engine.Problem.Flow;
import game.engine.Problem.Kind;
import game.engine.Problem.Move;
import game.engine.Problem.Popular;
import game.engine.Result;
import game.engine.Result.Overall;
import game.engine.Result.Score;
import game.engine.Result.Second;
import game.play.Attempts.Best;
import game.play.Errors.Refused;
import game.problem.Level;
import game.problem.Levels;
import game.search.Review;
import game.search.Reviewer;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@RestController
@RequestMapping("/api/levels")
class LevelController {

	/** @param locked whether whoever asks has to sign in first */
	record LevelSummary(String id, int number, int chapter, boolean locked, String title, Integer bestScore, int bestStars) {
	}

	/**
	 * What a player may know before the final test. Hidden parts are left out by not being listed here.
	 *
	 * @param busiest one thing that many reads ask for, if the level is about that
	 */
	record LevelView(String id, int number, String title, String story, String goal, int seconds, List<Flow> flows,
			double queriesPerRead, double queriesPerWrite, double distanceMs, int maxWaitSeconds, int fairWithinSeconds,
			Popular busiest, Move move, boolean uniqueIds, double delayLimitMs, double target, int budget, int goodCost, List<Component> offered, Map<String, Integer> limits,
			List<String> entryPoints, Design startingDesign, Integer bestScore, int bestStars) {

		/** @param own the player's best result, null if there is none */
		static LevelView of(Level level, Components components, Best own) {
			return new LevelView(level.id(), level.number(), level.title(), level.story(), level.goal(), level.seconds(),
					level.flows(), level.queriesPerRead(), level.queriesPerWrite(), level.distanceMs(), level.maxWaitSeconds(), level.fairWithinSeconds(),
					busiest(level), level.move(), level.known().uniqueIds(), level.delayLimitMs(), level.target(), level.budget(), level.goodCost(),
					level.offered().stream().map(components::find).toList(), level.limits(),
					components.entryPoints(), level.startingDesign(),
					own == null ? null : own.score(), own == null ? 0 : own.stars());
		}

		/** One item that many ask for is part of the story, so the player may see it. Otherwise null. */
		private static Popular busiest(Level level) {
			Popular popular = level.popular().get(Kind.READ);
			return popular != null && popular.items() == 1 ? popular : null;
		}
	}

	/** No score: it would leave out the hidden parts and mislead. */
	record TestResult(Overall overall, List<Second> timeline) {
	}

	/** @param attempt opens the review of what was submitted */
	record FinalResult(long attempt, Score score, Overall overall, List<Second> timeline, String lesson,
			Level.Source source) {
	}

	private final Levels levels;

	private final Components components;

	private final Engine engine;

	private final Reviewer reviewer;

	private final Attempts attempts;

	private final Guests guests;

	LevelController(Levels levels, Components components, Engine engine, Reviewer reviewer, Attempts attempts,
			Guests guests) {
		this.levels = levels;
		this.components = components;
		this.engine = engine;
		this.reviewer = reviewer;
		this.attempts = attempts;
		this.guests = guests;
	}

	@GetMapping
	List<LevelSummary> list(HttpServletRequest request) {
		Map<String, Best> best = best(request);
		boolean guest = Guests.signedIn().isEmpty();
		return levels.all().stream().map(level -> {
			Best own = best.get(level.id());
			return new LevelSummary(level.id(), level.number(), level.chapter(), level.needsAccount() && guest,
					level.title(), own == null ? null : own.score(),
					own == null ? 0 : own.stars());
		}).toList();
	}

	@GetMapping("/{id}")
	LevelView show(@PathVariable String id, HttpServletRequest request) {
		return LevelView.of(level(id), components, best(request).get(id));
	}

	@PostMapping("/{id}/test")
	TestResult test(@PathVariable String id, @RequestBody Design design, HttpServletRequest request,
			HttpServletResponse response) {
		Level level = level(id);
		Result result = run(design, level.known(), level.seed());
		guests.findOrCreate(request, response);
		return new TestResult(result.overall(), result.timeline());
	}

	@PostMapping("/{id}/submit")
	FinalResult submit(@PathVariable String id, @RequestBody Design design, HttpServletRequest request,
			HttpServletResponse response) {
		Level level = level(id);
		Result result = run(design, level.complete(), level.seed());
		UUID guest = guests.findOrCreate(request, response);
		long attempt = attempts.save(guest, id, design, result.score());
		return new FinalResult(attempt, result.score(), result.overall(), result.timeline(), level.lesson(), level.source());
	}

	/** What could be better about what was submitted. Asked for afterwards, because it takes many runs and nobody should wait for their score. */
	@GetMapping("/{id}/attempts/{attempt}/review")
	Review review(@PathVariable String id, @PathVariable long attempt, HttpServletRequest request) {
		Level level = level(id);
		Design design = guests.find(request)
			.flatMap(guest -> attempts.design(guest, id, attempt))
			.orElseThrow(() -> new Refused(HttpStatus.NOT_FOUND, "no_attempt", "There is no such attempt here. Only its own player can open its review."));
		return reviewer.review(design, level.complete(), level.seed(), run(design, level.complete(), level.seed()));
	}

	private Result run(Design design, Problem problem, long seed) {
		DesignCheck.require(design, problem, components);
		return engine.run(design, problem, seed);
	}

	/** Every request about one level comes through here, so none of them can skip the sign-in rule. */
	private Level level(String id) {
		Level level = levels.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
		if (level.needsAccount()) {
			Guests.mustBeSignedIn();
		}
		return level;
	}

	private Map<String, Best> best(HttpServletRequest request) {
		return guests.find(request).map(attempts::best).orElse(Map.of());
	}
}
