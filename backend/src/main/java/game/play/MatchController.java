package game.play;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Stream;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import game.engine.Balance;
import game.engine.Balance.Arena;
import game.engine.Balance.Badge;
import game.engine.Balance.BotLevel;
import game.engine.Component;
import game.engine.Components;
import game.engine.Design;
import game.engine.DesignCheck;
import game.engine.Engine;
import game.engine.InvalidDesignException;
import game.engine.InvalidDesignException.Issue;
import game.engine.Result;
import game.engine.Result.Overall;
import game.engine.Result.Score;
import game.engine.Result.Second;
import game.play.Errors.Refused;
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
	 * @param crate the match with a Supply Crate that is still closed, in either mode. Null if there is none
	 * @param picks components to pick before building, 0 if the case comes with them
	 * @param standing null in Casual
	 */
	record Lobby(Open open, Missed missed, Open crate, int readSeconds, int picks, int pickSeconds, int buildSeconds, int tests, int tieWithin, Standing standing) {
	}

	/**
	 * @param upAt the rating that opens the next arena, null in the last one
	 * @param downAt the rating at which the player drops an arena, null in the first one
	 * @param clearFirst the Solo level that opens Ranked, null once it has
	 */
	record Standing(int rating, int arena, Integer upAt, Integer downAt, LevelName clearFirst) {
	}

	record LevelName(String id, int number) {
	}

	enum Phase {
		READ, PICK, BUILD, OVER
	}

	enum Status {
		READING, PICKING, BUILDING, TESTING, DONE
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
	 * @param arena null in Casual
	 * @param picking null in a match without it
	 * @param result null until the match is over
	 */
	record MatchView(UUID id, Phase phase, long msLeft, int testsLeft, Integer rating, Integer arena, Picking picking, Opponent opponent,
			LevelView problem, MatchResult result) {
	}

	/**
	 * What this player picks. The opponent's picks are not mentioned anywhere.
	 *
	 * @param from the same for both players
	 * @param picks so far. Once building has started there are always as many as there should be
	 * @param variant what this player may pick in place of a basic component, null if they have nothing like that
	 */
	record Picking(int most, List<String> from, List<String> picks, Variant variant) {
	}

	record Variant(Component part, String insteadOf) {
	}

	/** @param variant what was in it, null while it is closed */
	record Crate(Variant variant) {
	}

	record Picked(List<String> picks) {
	}

	record Side(Design design, Score score, Overall overall, List<Second> timeline) {

		static Side of(Design design, Result result) {
			return new Side(design, result.score(), result.overall(), result.timeline());
		}
	}

	/**
	 * @param you null if the player submitted nothing in time, and then there is no review either
	 * @param badge earned with this match, null if none was
	 * @param crate the Supply Crate this match earned, null if it earned none
	 * @param rating null in Casual
	 */
	record MatchResult(Outcome outcome, Reason reason, Side you, Side opponent, Review review, String lesson,
			Level.Source source, String badge, Crate crate, RatingChange rating) {
	}

	/** @param arenaAfter where the next match is */
	record RatingChange(int before, int after, int arenaBefore, int arenaAfter) {
	}

	private final Cases cases;

	private final Components components;

	private final Engine engine;

	private final Bot bot;

	private final Reviewer reviewer;

	private final Balance balance;

	private final Matches matches;

	private final Crates crates;

	private final Guests guests;

	private final Attempts attempts;

	private final Levels levels;

	private final JsonMapper json;

	MatchController(Cases cases, Components components, Engine engine, Bot bot, Reviewer reviewer, Balance balance,
			Matches matches, Crates crates, Guests guests, Attempts attempts, Levels levels, JsonMapper json) {
		this.cases = cases;
		this.components = components;
		this.engine = engine;
		this.bot = bot;
		this.reviewer = reviewer;
		this.balance = balance;
		this.matches = matches;
		this.crates = crates;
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
		Missed missed = guest.flatMap(player -> matches.missed(player, mode)).orElse(null);
		Open crate = guest.flatMap(crates::waiting).orElse(null);
		if (mode == Mode.CASUAL) {
			return new Lobby(open, missed, crate, rules.readSeconds(), 0, 0, rules.buildSeconds(), rules.tests(), rules.tieWithin(), null);
		}
		Balance.Ranked ranked = balance.ranked();
		Arena arena = matches.arena(guest.orElseThrow());
		Standing standing = new Standing(matches.rating(guest.orElseThrow()), arena.number(),
				arena.number() == ranked.arenas().size() ? null : (Integer) ranked.arena(arena.number() + 1).fromRating(),
				arena.number() == 1 ? null : (Integer) ranked.leaveAt(arena), clearFirst(guest.orElseThrow()));
		return new Lobby(open, missed, crate, rules.readSeconds(), arena.picks(), ranked.pickSeconds(), arena.buildSeconds(), rules.tests(),
				rules.tieWithin(), standing);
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
		long seed = ThreadLocalRandom.current().nextLong();
		Integer rating = mode == Mode.RANKED ? matches.rating(guest) : null;
		Arena arena = mode == Mode.RANKED ? matches.arena(guest) : null;
		Level level = next(guest, mode, arena);
		Rival rival = (rating == null ? Optional.<Rival>empty() : saved(guest, level, seed, rating))
			.orElseGet(() -> bot(guest, level, seed, rating, arena));
		return matches.start(guest, mode, level.id(), seed, rating, arena, rival);
	}

	/**
	 * The first case this player has not had yet, or else the one from longest ago. So none comes twice in a row, as long as
	 * there are two.
	 *
	 * @param arena null in Casual
	 */
	private Level next(UUID guest, Mode mode, Arena arena) {
		List<String> played = matches.playedCases(guest, mode);
		return cases.of(mode)
			.stream()
			.filter(level -> arena == null || level.chapter() == arena.number())
			.min(Comparator.comparingInt(level -> played.indexOf(level.id())))
			.orElseThrow();
	}

	/** What another player submitted for this case, tested again with the traffic of this match. */
	private Optional<Rival> saved(UUID guest, Level level, long seed, int rating) {
		for (Saved saved : matches.saved(guest, level.id(), rating)) {
			Design design = saved(saved.design());
			// The case may have changed since it was played.
			if (DesignCheck.all(design, withVariant(level).known(), components).isEmpty()) {
				Result result = engine.run(design, level.complete(), seed);
				return Optional.of(new Rival(saved.name(), saved.rating(), design, result.score().total(), result.overall().cost(), null,
						saved.match()));
			}
		}
		return Optional.empty();
	}

	/**
	 * A bot gets what a player gets: the case, the same components and as many picks. It cannot see what the player picks.
	 *
	 * @param rating the player's, null in Casual
	 * @param arena null in Casual
	 */
	private Rival bot(UUID guest, Level level, long seed, Integer rating, Arena arena) {
		Balance.Casual rules = balance.casual();
		Random random = new Random(seed);
		String name = rules.names().get(random.nextInt(rules.names().size()));
		int within = balance.ranked().botWithin();
		Integer botRating = rating == null ? null : (Integer) Math.max(0, rating + random.nextInt(-within, within + 1));
		BotLevel strength = botRating == null ? rules.botFor(matches.skill(guest)) : arena.botFor(botRating);
		Design design = bot.play(level.startingDesign(), level.known(), arena == null ? 0 : arena.picks(), balance.ranked().free(), seed, strength);
		Result result = engine.run(design, level.complete(), seed);
		return new Rival(name, botRating, design, result.score().total(), result.overall().cost(), strength.most(), null);
	}

	@GetMapping("/{id}")
	MatchView show(@PathVariable Mode mode, @PathVariable UUID id, HttpServletRequest request) {
		return view(find(mode, id, request));
	}

	/** Keeps what the player has picked so far, so it is still there after a reload. The last ones when the time is up count. */
	@PostMapping("/{id}/pick")
	MatchView pick(@PathVariable Mode mode, @PathVariable UUID id, @RequestBody Picked picked, HttpServletRequest request) {
		Match match = find(mode, id, request);
		if (!match.hasPicking()) {
			throw new Refused("no_picking", "This match comes with its parts. There is nothing to pick.");
		}
		List<String> picks = picked.picks();
		int most = most(match);
		List<String> basic = picks == null ? List.of() : basic(picks);
		if (picks == null || picks.size() > most || new HashSet<>(basic).size() < picks.size() || !pool(fullLevel(match)).containsAll(basic)) {
			throw new InvalidDesignException(List.of(new Issue("bad_picks", "Pick up to " + most + " different parts from the ones on offer.")));
		}
		if (picks.contains(balance.crate().gives()) && !crates.hasOpened(match.guestId())) {
			throw new InvalidDesignException(List.of(new Issue("not_owned", "You do not have this one yet. It comes out of a Supply Crate.")));
		}
		if (!matches.pick(match, picks)) {
			Match now = find(mode, id, request);
			throw phase(now) == Phase.BUILD ? new Refused("picks_final", "Picking is over. Build with the parts you have.") : refusal(now);
		}
		return view(find(mode, id, request));
	}

	private int most(Match match) {
		return balance.ranked().arena(match.arena()).picks();
	}

	/** The same picks, with the basic component for a variant. */
	private List<String> basic(List<String> picks) {
		return picks.stream().map(type -> balance.crate().gives().equals(type) ? balance.crate().insteadOf() : type).toList();
	}

	private Variant variant() {
		return new Variant(components.find(balance.crate().gives()), balance.crate().insteadOf());
	}

	/** For a design from someone who may have had the variant. */
	private Level withVariant(Level level) {
		return level.offering(Stream.concat(level.offered().stream(), Stream.of(balance.crate().gives())).toList());
	}

	private boolean usesVariant(String design) {
		return design != null && saved(design).nodes().stream().anyMatch(node -> node.type().equals(balance.crate().gives()));
	}

	/** What there is to pick from. */
	private List<String> pool(Level level) {
		return level.offered().stream().filter(type -> !balance.ranked().free().contains(type)).toList();
	}

	/** What the player picked. When the time is up, whatever is missing is drawn from the rest, the same after every reload. */
	private List<String> picks(Match match) {
		List<String> picks = match.picks() == null ? new ArrayList<>() : new ArrayList<>(List.of(json.readValue(match.picks(), String[].class)));
		if (phase(match) == Phase.BUILD || phase(match) == Phase.OVER) {
			List<String> others = new ArrayList<>(pool(fullLevel(match)));
			others.removeAll(basic(picks));
			Collections.shuffle(others, new Random(match.seed()));
			picks.addAll(others.subList(0, most(match) - picks.size()));
		}
		return picks;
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

	/** Opens the Supply Crate this match earned. A second time shows what was in it again. */
	@PostMapping(path = "/{id}/crate", consumes = MediaType.APPLICATION_JSON_VALUE)
	MatchView open(@PathVariable Mode mode, @PathVariable UUID id, HttpServletRequest request) {
		Match match = find(mode, id, request);
		if (!crates.open(match.id())) {
			throw new Refused("no_crate", "There is no Supply Crate in this match.");
		}
		return view(match);
	}

	private Match find(Mode mode, UUID id, HttpServletRequest request) {
		mayPlay(mode);
		return guests.find(request)
			.flatMap(guest -> matches.find(guest, id))
			.filter(match -> match.mode() == mode)
			.orElseThrow(() -> new Refused(HttpStatus.NOT_FOUND, "no_match", "There is no such match here. Only its own player can open it."));
	}

	private Level fullLevel(Match match) {
		return cases.find(match.mode(), match.caseId()).orElseThrow();
	}

	/** The case with what this player can build with. Before the picks are final, that is all there is to pick from. */
	private Level level(Match match) {
		Level level = fullLevel(match);
		boolean picked = match.hasPicking() && match.toBuildMs() <= 0;
		return picked ? level.offering(Stream.concat(balance.ranked().free().stream(), picks(match).stream()).toList()) : level;
	}

	private static Phase phase(Match match) {
		if (match.isOver()) {
			return Phase.OVER;
		}
		if (match.toBuildMs() <= 0) {
			return Phase.BUILD;
		}
		return match.hasPicking() && match.toPickMs() <= 0 ? Phase.PICK : Phase.READ;
	}

	private Verdict verdict(Match match, int score, int cost) {
		return Verdict.of(score, cost, match.opponentScore(), match.opponentCost(), balance.casual().tieWithin());
	}

	private static Refused refusal(Match now) {
		if (now.isOver()) {
			return new Refused("over", "This match is over.");
		}
		return switch (phase(now)) {
			case READ -> new Refused("reading", "Read the case first. " + (now.hasPicking() ? "Picking" : "Building") + " starts in a moment.");
			case PICK -> new Refused("picking", "Pick your parts first. Building starts in a moment.");
			default -> new Refused("no_tests", "You have no tests left. Submit when you are ready.");
		};
	}

	private MatchView view(Match match) {
		Phase phase = phase(match);
		// The review stays with the player's own parts, but the page also draws the other design.
		Level shown = phase == Phase.OVER ? fullLevel(match) : level(match);
		if (phase == Phase.OVER && (usesVariant(match.design()) || usesVariant(match.opponentDesign()))) {
			shown = withVariant(shown);
		}
		long msLeft = switch (phase) {
			case READ -> match.hasPicking() ? match.toPickMs() : match.toBuildMs();
			case PICK -> match.toBuildMs();
			case BUILD -> Math.max(0, match.toEndMs());
			case OVER -> 0;
		};
		Picking picking = match.hasPicking() ? new Picking(most(match), pool(fullLevel(match)), picks(match),
				crates.hasOpened(match.guestId()) ? variant() : null) : null;
		return new MatchView(match.id(), phase, msLeft, match.testsLeft(), match.rating(), match.arena(), picking,
				new Opponent(match.opponent(), status(match, phase), match.opponentRating()), LevelView.of(shown, components, null),
				phase == Phase.OVER ? result(match, level(match)) : null);
	}

	/** Worked out again from the saved designs, which always gives the same. */
	private MatchResult result(Match match, Level level) {
		Design theirs = saved(match.opponentDesign());
		RatingChange rating = ratingChange(match);
		Side opponent = Side.of(theirs, engine.run(theirs, level.complete(), match.seed()));
		if (match.design() == null) {
			return new MatchResult(Verdict.TOO_LATE.outcome(), Verdict.TOO_LATE.reason(), null, opponent, null, level.lesson(),
					level.source(), null, null, rating);
		}
		Design design = saved(match.design());
		Result result = engine.run(design, level.complete(), match.seed());
		Verdict verdict = verdict(match, match.score(), match.cost());
		return new MatchResult(verdict.outcome(), verdict.reason(), Side.of(design, result), opponent,
				reviewer.review(design, level.complete(), match.seed(), result), level.lesson(), level.source(), badge(match),
				crates.openedFrom(match.id()).map(opened -> new Crate(opened ? variant() : null)).orElse(null), rating);
	}

	private RatingChange ratingChange(Match match) {
		if (match.rating() == null) {
			return null;
		}
		int after = match.rating() + match.ratingChange();
		return new RatingChange(match.rating(), after, match.arena(), balance.ranked().arenaAt(match.arena(), after).number());
	}

	private String badge(Match match) {
		if (!match.countsForCasual() || !Outcome.WIN.name().equals(match.outcome())) {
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
		if (match.isChallenge()) {
			return Status.DONE; // the player knows that this design was there before
		}
		if (phase != Phase.BUILD) {
			return phase == Phase.READ ? Status.READING : phase == Phase.PICK ? Status.PICKING : Status.DONE;
		}
		Balance.Casual rules = balance.casual();
		Random random = new Random(match.seed());
		int buildSeconds = match.buildSeconds();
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
}
