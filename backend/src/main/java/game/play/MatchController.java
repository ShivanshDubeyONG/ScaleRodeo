package game.play;

import java.util.Comparator;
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
import game.play.Matches.Open;
import game.play.Matches.Rival;
import game.play.Matches.Saved;
import game.play.Verdict.Outcome;
import game.play.Verdict.Reason;
import game.problem.Cases;
import game.problem.Level;
import game.problem.Levels;
import game.problem.Mode;
import game.search.Bot;
import game.search.Review;
import game.search.Reviewer;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

/**
 * Casual and Ranked: one player against one opponent, on the same case with the same seed. Casual is open to guests. Ranked
 * needs an account and one Solo level, and its result changes the rating.
 */
@RestController
@RequestMapping("/api/{mode:casual|ranked}")
class MatchController {

	/**
	 * What to know before playing.
	 *
	 * @param open the match this player is in, in either mode. Null if there is none
	 * @param missed the last one, if its time ran out. Otherwise null
	 * @param standing null in Casual
	 */
	record Lobby(Open open, Missed missed, int readSeconds, int buildSeconds, int tests, int tieWithin, Standing standing) {
	}

	/** @param clearFirst the Solo level that opens Ranked, null once it has */
	record Standing(int rating, int arena, LevelName clearFirst) {
	}

	record LevelName(String id, int number) {
	}

	enum Phase {
		READ, BUILD, OVER
	}

	enum Status {
		READING, BUILDING, TESTING, DONE
	}

	/**
	 * All that a player may know about the other one before the final test.
	 *
	 * @param rating null in Casual
	 */
	record Opponent(String name, Status status, Integer rating) {
	}

	/**
	 * @param msLeft until this phase ends
	 * @param rating the player's when the match began, null in Casual
	 * @param result null until the match is over
	 */
	record MatchView(UUID id, Phase phase, long msLeft, int testsLeft, Integer rating, Opponent opponent, LevelView problem,
			MatchResult result) {
	}

	record Side(Design design, Score score, Overall overall, List<Second> timeline) {

		static Side of(Design design, Result result) {
			return new Side(design, result.score(), result.overall(), result.timeline());
		}
	}

	/**
	 * @param you null if the player submitted nothing in time, and then there is no review either
	 * @param badge earned with this match, null if none was
	 * @param rating null in Casual
	 */
	record MatchResult(Outcome outcome, Reason reason, Side you, Side opponent, Review review, String lesson,
			Level.Source source, String badge, RatingChange rating) {
	}

	record RatingChange(int before, int after) {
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

	private final Attempts attempts;

	private final Levels levels;

	private final JsonMapper json;

	MatchController(Cases cases, Components components, Engine engine, Bot bot, Reviewer reviewer, Balance balance,
			Matches matches, Guests guests, Attempts attempts, Levels levels, JsonMapper json) {
		this.cases = cases;
		this.components = components;
		this.engine = engine;
		this.bot = bot;
		this.reviewer = reviewer;
		this.balance = balance;
		this.matches = matches;
		this.guests = guests;
		this.attempts = attempts;
		this.levels = levels;
		this.json = json;
	}

	@GetMapping
	Lobby lobby(@PathVariable Mode mode, HttpServletRequest request) {
		mayPlay(mode);
		Balance.Casual rules = balance.casual();
		Optional<UUID> guest = guests.find(request);
		Open open = guest.flatMap(matches::open).orElse(null); // first, because this ends a match that is out of time
		Integer rating = mode == Mode.RANKED ? matches.rating(guest.orElseThrow()) : null;
		Standing standing = rating == null ? null
				: new Standing(rating, balance.ranked().arenaOf(rating).number(), clearFirst(guest.orElseThrow()));
		return new Lobby(open, guest.flatMap(player -> matches.missed(player, mode)).orElse(null), rules.readSeconds(),
				buildSeconds(rating), rules.tests(), rules.tieWithin(), standing);
	}

	private static void mayPlay(Mode mode) {
		if (mode == Mode.RANKED) {
			Guests.mustBeSignedIn();
		}
	}

	/** The Solo level this player has to clear before Ranked, or null. */
	private LevelName clearFirst(UUID player) {
		Level needed = levels.all().stream().filter(level -> level.number() == balance.ranked().afterLevel()).findFirst().orElseThrow();
		Attempts.Best best = attempts.best(player).get(needed.id());
		return best != null && best.stars() > 0 ? null : new LevelName(needed.id(), needed.number());
	}

	/** @param rating the player's when the match began, null in Casual */
	private int buildSeconds(Integer rating) {
		return rating == null ? balance.casual().buildSeconds() : balance.ranked().arenaOf(rating).buildSeconds();
	}

	/** Finds an opponent and starts the clock, or goes on with the match this player is in. */
	@PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
	Open start(@PathVariable Mode mode, HttpServletRequest request, HttpServletResponse response) {
		mayPlay(mode);
		UUID guest = guests.findOrCreate(request, response);
		Optional<Open> open = matches.open(guest);
		if (open.isPresent()) {
			return open.get();
		}
		LevelName needed = mode == Mode.RANKED ? clearFirst(guest) : null;
		if (needed != null) {
			throw new Refused("not_open", "Get a star at Solo Level " + needed.number() + " first. Then Ranked opens.");
		}
		Level level = next(guest, mode);
		long seed = ThreadLocalRandom.current().nextLong();
		Integer rating = mode == Mode.RANKED ? matches.rating(guest) : null;
		Rival rival = (rating == null ? Optional.<Rival>empty() : saved(guest, level, seed, rating))
			.orElseGet(() -> bot(guest, level, seed, rating));
		return matches.start(guest, mode, level.id(), seed, buildSeconds(rating), rating, rival);
	}

	/** The first case this player has not had yet, or else the one from longest ago. So none comes twice in a row. */
	private Level next(UUID guest, Mode mode) {
		List<String> played = matches.playedCases(guest, mode);
		return cases.of(mode).stream().min(Comparator.comparingInt(level -> played.indexOf(level.id()))).orElseThrow();
	}

	/** What another player submitted for this case, tested again with the traffic of this match. */
	private Optional<Rival> saved(UUID guest, Level level, long seed, int rating) {
		for (Saved saved : matches.saved(guest, level.id(), rating)) {
			Design design = saved(saved.design());
			// The case may have changed since it was played.
			if (DesignCheck.all(design, level.known(), components).isEmpty()) {
				Result result = engine.run(design, level.complete(), seed);
				return Optional.of(new Rival(saved.name(), saved.rating(), design, result.score().total(), result.overall().cost(), null,
						saved.match()));
			}
		}
		return Optional.empty();
	}

	/** @param rating the player's, null in Casual */
	private Rival bot(UUID guest, Level level, long seed, Integer rating) {
		Balance.Casual rules = balance.casual();
		Random random = new Random(seed);
		String name = rules.names().get(random.nextInt(rules.names().size()));
		int within = balance.ranked().botWithin();
		Integer own = rating == null ? null : (Integer) Math.max(0, rating + random.nextInt(-within, within + 1));
		// A new player's rating and a new player's hidden skill meet the same bot, and both grow at the same pace from there.
		int skill = own == null ? matches.skill(guest)
				: Math.clamp(rules.startSkill() + own - balance.ranked().startRating(), 0, rules.mostSkill());
		BotLevel strength = rules.botFor(skill);
		Design design = bot.build(level.startingDesign(), level.known(), seed, strength);
		Result result = engine.run(design, level.complete(), seed);
		return new Rival(name, own, design, result.score().total(), result.overall().cost(), strength.most(), null);
	}

	@GetMapping("/{id}")
	MatchView show(@PathVariable Mode mode, @PathVariable UUID id, HttpServletRequest request) {
		return view(find(mode, id, request));
	}

	@PostMapping("/{id}/test")
	TestResult test(@PathVariable Mode mode, @PathVariable UUID id, @RequestBody Design design, HttpServletRequest request) {
		Match match = find(mode, id, request);
		Level level = level(match);
		// First, so a board that cannot run does not cost a test.
		DesignCheck.require(design, level.known(), components);
		if (!matches.takeTest(match)) {
			throw refusal(find(mode, id, request));
		}
		Result result = engine.run(design, level.known(), match.seed());
		return new TestResult(result.overall(), result.timeline());
	}

	@PostMapping("/{id}/submit")
	MatchView submit(@PathVariable Mode mode, @PathVariable UUID id, @RequestBody Design design,
			HttpServletRequest request) {
		Match match = find(mode, id, request);
		Level level = level(match);
		DesignCheck.require(design, level.known(), components);
		Result result = engine.run(design, level.complete(), match.seed());
		int score = result.score().total();
		int cost = result.overall().cost();
		if (!matches.finish(match, design, score, cost, verdict(match, score, cost).outcome())) {
			throw refusal(find(mode, id, request));
		}
		return view(find(mode, id, request));
	}

	private Match find(Mode mode, UUID id, HttpServletRequest request) {
		mayPlay(mode);
		return guests.find(request)
			.flatMap(guest -> matches.find(guest, id))
			.filter(match -> match.mode() == mode)
			.orElseThrow(NoMatch::new);
	}

	private Level level(Match match) {
		return cases.find(match.mode(), match.caseId()).orElseThrow();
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
		return new MatchView(match.id(), phase, msLeft, match.testsLeft(), match.rating(),
				new Opponent(match.opponent(), status(match, phase), match.opponentRating()), LevelView.of(level, components, null), phase == Phase.OVER ? result(match, level) : null);
	}

	/** Worked out again from the saved designs, which always gives the same. */
	private MatchResult result(Match match, Level level) {
		Design theirs = saved(match.opponentDesign());
		RatingChange rating = match.rating() == null ? null
				: new RatingChange(match.rating(), match.rating() + match.ratingChange());
		Side opponent = Side.of(theirs, engine.run(theirs, level.complete(), match.seed()));
		if (match.design() == null) {
			return new MatchResult(Verdict.TOO_LATE.outcome(), Verdict.TOO_LATE.reason(), null, opponent, null, level.lesson(),
					level.source(), null, rating);
		}
		Design design = saved(match.design());
		Result result = engine.run(design, level.complete(), match.seed());
		Verdict verdict = verdict(match, match.score(), match.cost());
		return new MatchResult(verdict.outcome(), verdict.reason(), Side.of(design, result), opponent,
				reviewer.review(design, level.complete(), match.seed(), result), level.lesson(), level.source(), badge(match), rating);
	}

	private String badge(Match match) {
		if (match.mode() != Mode.CASUAL || !Outcome.WIN.name().equals(match.outcome())) {
			return null;
		}
		int win = matches.casualWinNumber(match);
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
		int buildSeconds = buildSeconds(match.rating());
		double done = buildSeconds * random.nextDouble(rules.doneFrom(), rules.doneTo());
		double now = buildSeconds - match.toEndMs() / 1000.0;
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
