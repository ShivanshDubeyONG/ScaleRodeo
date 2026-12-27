package game.play;

import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import game.engine.Balance;
import game.engine.Balance.Badge;
import game.engine.Balance.BotLevel;
import game.engine.Components;
import game.engine.Design;
import game.engine.DesignCheck;
import game.engine.Engine;
import game.engine.InvalidDesignException.Issue;
import game.engine.Result;
import game.engine.Result.Overall;
import game.engine.Result.Score;
import game.engine.Result.Second;
import game.play.Errors.Rejection;
import game.play.LevelController.LevelView;
import game.play.LevelController.TestResult;
import game.play.Matches.Match;
import game.play.Matches.Missed;
import game.play.Verdict.Outcome;
import game.play.Verdict.Reason;
import game.problem.Cases;
import game.problem.Level;
import game.search.Bot;
import game.search.Review;
import game.search.Reviewer;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

/** Casual: one player against one opponent, on the same case with the same seed. Open to guests. */
@RestController
@RequestMapping("/api/casual")
class CasualController {

	record MatchId(UUID match) {
	}

	/**
	 * What to know before playing.
	 *
	 * @param match the one this player is in, null if there is none
	 * @param missed the last one, if its time ran out. Otherwise null
	 */
	record Lobby(UUID match, Missed missed, int readSeconds, int buildSeconds, int tests, int tieWithin) {
	}

	enum Phase {
		READ, BUILD, OVER
	}

	enum Status {
		READING, BUILDING, TESTING, DONE
	}

	/** All that a player may know about the other one before the final test. */
	record Opponent(String name, Status status) {
	}

	/**
	 * @param msLeft until this phase ends
	 * @param result null until the match is over
	 */
	record MatchView(UUID id, Phase phase, long msLeft, int testsLeft, Opponent opponent, LevelView problem, MatchResult result) {
	}

	record Side(Design design, Score score, Overall overall, List<Second> timeline) {

		static Side of(Design design, Result result) {
			return new Side(design, result.score(), result.overall(), result.timeline());
		}
	}

	/**
	 * @param you null if the player submitted nothing in time, and then there is no review either
	 * @param badge earned with this match, null if none was
	 */
	record MatchResult(Outcome outcome, Reason reason, Side you, Side opponent, Review review, String lesson,
			Level.Source source, String badge) {
	}

	/** There is no such match, or it is someone else's. Which of the two is not said. */
	static class NoMatch extends RuntimeException {
	}

	/** The rules of the match do not allow this now. */
	static class Refused extends RuntimeException {

		private final String code;

		Refused(String code, String message) {
			super(message);
			this.code = code;
		}
	}

	private final Cases cases;

	private final Components components;

	private final Engine engine;

	private final Bot bot;

	private final Reviewer reviewer;

	private final Balance balance;

	private final Matches matches;

	private final Guests guests;

	private final JsonMapper json;

	CasualController(Cases cases, Components components, Engine engine, Bot bot, Reviewer reviewer, Balance balance,
			Matches matches, Guests guests, JsonMapper json) {
		this.cases = cases;
		this.components = components;
		this.engine = engine;
		this.bot = bot;
		this.reviewer = reviewer;
		this.balance = balance;
		this.matches = matches;
		this.guests = guests;
		this.json = json;
	}

	@GetMapping
	Lobby lobby(HttpServletRequest request) {
		Balance.Casual rules = balance.casual();
		Optional<UUID> guest = guests.find(request);
		UUID open = guest.flatMap(matches::open).orElse(null); // first, because this ends a match that is out of time
		return new Lobby(open, guest.flatMap(matches::missed).orElse(null), rules.readSeconds(), rules.buildSeconds(),
				rules.tests(), rules.tieWithin());
	}

	/** Finds an opponent and starts the clock, or goes on with the match this player is in. */
	@PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
	MatchId start(HttpServletRequest request, HttpServletResponse response) {
		UUID guest = guests.findOrCreate(request, response);
		Optional<UUID> open = matches.open(guest);
		if (open.isPresent()) {
			return new MatchId(open.get());
		}
		Level level = cases.all().get(matches.played(guest) % cases.all().size());
		long seed = ThreadLocalRandom.current().nextLong();
		Balance.Casual rules = balance.casual();
		BotLevel strength = rules.botFor(matches.skill(guest));
		Design design = bot.build(level.startingDesign(), level.known(), seed, strength);
		Result result = engine.run(design, level.complete(), seed);
		String name = rules.names().get(new Random(seed).nextInt(rules.names().size()));
		return new MatchId(matches.start(guest, level.id(), seed, name, design, result.score().total(), result.overall().cost(), strength.most()));
	}

	@GetMapping("/{id}")
	MatchView show(@PathVariable UUID id, HttpServletRequest request) {
		return view(find(id, request));
	}

	@PostMapping("/{id}/test")
	TestResult test(@PathVariable UUID id, @RequestBody Design design, HttpServletRequest request) {
		Match match = find(id, request);
		Level level = level(match);
		// First, so a board that cannot run does not cost a test.
		DesignCheck.require(design, level.known(), components);
		if (!matches.takeTest(match)) {
			throw refusal(find(id, request));
		}
		Result result = engine.run(design, level.known(), match.seed());
		return new TestResult(result.overall(), result.timeline());
	}

	@PostMapping("/{id}/submit")
	MatchView submit(@PathVariable UUID id, @RequestBody Design design, HttpServletRequest request) {
		Match match = find(id, request);
		Level level = level(match);
		DesignCheck.require(design, level.known(), components);
		Result result = engine.run(design, level.complete(), match.seed());
		int score = result.score().total();
		int cost = result.overall().cost();
		if (!matches.finish(match, design, score, cost, verdict(match, score, cost).outcome())) {
			throw refusal(find(id, request));
		}
		return view(find(id, request));
	}

	private Match find(UUID id, HttpServletRequest request) {
		return guests.find(request)
			.flatMap(guest -> matches.find(guest, id))
			.orElseThrow(NoMatch::new);
	}

	private Level level(Match match) {
		return cases.find(match.caseId()).orElseThrow();
	}

	private Verdict verdict(Match match, int score, int cost) {
		return Verdict.of(score, cost, match.opponentScore(), match.opponentCost(), balance.casual().tieWithin());
	}

	private static Refused refusal(Match now) {
		if (now.isOver()) {
			return new Refused("over", "This match is over.");
		}
		return now.toBuildMs() > 0 ? new Refused("reading", "Read the case first. Building starts in a moment.")
				: new Refused("no_tests", "You have no tests left. Submit when you are ready.");
	}

	private MatchView view(Match match) {
		Level level = level(match);
		Phase phase = match.isOver() ? Phase.OVER : match.toBuildMs() > 0 ? Phase.READ : Phase.BUILD;
		long msLeft = switch (phase) {
			case READ -> match.toBuildMs();
			case BUILD -> Math.max(0, match.toEndMs());
			case OVER -> 0;
		};
		return new MatchView(match.id(), phase, msLeft, match.testsLeft(), new Opponent(match.opponent(), status(match, phase)),
				LevelView.of(level, components, null), phase == Phase.OVER ? result(match, level) : null);
	}

	/** Worked out again from the saved designs, which always gives the same. */
	private MatchResult result(Match match, Level level) {
		Design theirs = saved(match.opponentDesign());
		Side opponent = Side.of(theirs, engine.run(theirs, level.complete(), match.seed()));
		if (match.design() == null) {
			return new MatchResult(Verdict.TOO_LATE.outcome(), Verdict.TOO_LATE.reason(), null, opponent, null, level.lesson(),
					level.source(), null);
		}
		Design design = saved(match.design());
		Result result = engine.run(design, level.complete(), match.seed());
		Verdict verdict = verdict(match, match.score(), match.cost());
		return new MatchResult(verdict.outcome(), verdict.reason(), Side.of(design, result), opponent,
				reviewer.review(design, level.complete(), match.seed(), result), level.lesson(), level.source(), badge(match));
	}

	private String badge(Match match) {
		if (!Outcome.WIN.name().equals(match.outcome())) {
			return null;
		}
		int win = matches.winNumber(match);
		return balance.progress()
			.badges()
			.stream()
			.filter(badge -> badge.casualWins() != null && badge.casualWins() == win)
			.map(Badge::id)
			.findFirst()
			.orElse(null);
	}

	/** What the opponent seems to be doing. The seed decides when, so it is the same after a reload. */
	private Status status(Match match, Phase phase) {
		if (phase != Phase.BUILD) {
			return phase == Phase.READ ? Status.READING : Status.DONE;
		}
		Balance.Casual rules = balance.casual();
		Random random = new Random(match.seed());
		double done = rules.buildSeconds() * random.nextDouble(rules.doneFrom(), rules.doneTo());
		double now = rules.buildSeconds() - match.toEndMs() / 1000.0;
		if (now >= done) {
			return Status.DONE;
		}
		for (int test = 1; test <= rules.tests(); test++) {
			double from = done * test / (rules.tests() + 1);
			if (now >= from && now < from + rules.testingSeconds()) {
				return Status.TESTING;
			}
		}
		return Status.BUILDING;
	}

	private Design saved(String design) {
		return json.readValue(design, Design.class);
	}

	@ExceptionHandler
	@ResponseStatus(HttpStatus.NOT_FOUND)
	Rejection noMatch(NoMatch none) {
		return new Rejection(List.of(new Issue("no_match", "There is no such match here. Only its own player can open it.")));
	}

	@ExceptionHandler
	@ResponseStatus(HttpStatus.CONFLICT)
	Rejection refused(Refused refused) {
		return new Rejection(List.of(new Issue(refused.code, refused.getMessage())));
	}
}
