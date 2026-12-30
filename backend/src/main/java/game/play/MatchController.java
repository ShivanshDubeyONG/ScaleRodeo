package game.play;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.stream.Stream;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import game.engine.Attacks;
import game.engine.Attacks.Attack;
import game.engine.Balance;
import game.engine.Balance.Arena;
import game.engine.Balance.Badge;
import game.engine.Component;
import game.engine.Components;
import game.engine.Design;
import game.engine.DesignCheck;
import game.engine.Engine;
import game.engine.InvalidDesignException;
import game.engine.InvalidDesignException.Issue;
import game.engine.Problem;
import game.engine.Problem.Effect;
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
import game.play.Matches.Seen;
import game.play.QuickFire.Reply;
import game.play.QuickFire.Asked;
import game.play.QuickFire.Point;
import game.play.QuickFire.Step;
import game.play.Verdict.Outcome;
import game.play.Verdict.Reason;
import game.problem.Cases;
import game.problem.Level;
import game.problem.Mode;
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
	 * @param missed the last one, if it was lost by being away. Otherwise null
	 * @param crate the match with a Supply Crate that is still closed, in either mode. Null if there is none
	 * @param searchSeconds how long the search for a live opponent takes at most
	 * @param graceSeconds how long a player may be away from a live opponent
	 * @param picks components to pick before building, 0 if the case comes with them
	 * @param attacks how many each player chooses for the other design, 0 without an attack phase
	 * @param attackSeconds for choosing them
	 * @param standing null in Casual
	 */
	record Lobby(Open open, Missed missed, Open crate, int searchSeconds, int graceSeconds, int readSeconds, int picks, int pickSeconds, int buildSeconds, int tests, int tieWithin, int attacks, int attackSeconds, Standing standing) {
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
		/** WAIT is after submitting, until the other one has too. ATTACK is for choosing attacks. QUICK is the quick-fire round after a close match. */
		READ, PICK, BUILD, WAIT, ATTACK, QUICK, OVER
	}

	enum Status {
		READING, PICKING, BUILDING, TESTING, DONE, ATTACKING, ANSWERING, AWAY
	}

	/**
	 * All that a player may know about the other one before the final test.
	 *
	 * @param rating null in Casual
	 * @param msToReturn how long someone who is away has left before the match is lost for them. Null if they are not
	 */
	record Opponent(String name, Status status, Integer rating, Long msToReturn) {
	}

	/**
	 * @param msLeft until this phase ends
	 * @param connected false if the server hears nothing from this player, though a live match needs that
	 * @param rating the player's when the match began, null in Casual
	 * @param arena null in Casual
	 * @param picking null in a match without it
	 * @param design what this player submitted, null if nothing yet
	 * @param attack null unless it is the time to choose attacks
	 * @param quick null without quick-fire
	 * @param result null until the match is over
	 */
	record MatchView(UUID id, Phase phase, long msLeft, boolean connected, int testsLeft, Integer rating, Integer arena, Picking picking, Opponent opponent,
			LevelView problem, Design design, AttackPhase attack, Quick quick, MatchResult result) {
	}

	/**
	 * @param design what the other player built
	 * @param points of the 100 that surviving the attacks is worth
	 * @param options every attack it can get
	 * @param chosen so far
	 * @param ready whether that is final
	 */
	record AttackPhase(int count, int points, Design design, List<Attack> options, List<Attack> chosen, boolean ready) {
	}

	/** @param ready whether these are final */
	record Chosen(List<Attack> attacks, boolean ready) {
	}

	/**
	 * The quick-fire round.
	 *
	 * @param questions how many there will be
	 * @param open whether the last one in the list takes answers now
	 * @param asked those that have opened so far
	 */
	record Quick(int score, int opponentScore, int questions, boolean open, List<QuickQuestion> asked) {
	}

	/**
	 * While a question is open, nothing below {@code yours} is there.
	 *
	 * @param yours what this player answered, null if nothing yet
	 * @param theirs null if they did not answer
	 */
	record QuickQuestion(String question, List<String> options, Integer yours, Integer theirs, Integer yourMs, Integer theirMs, Integer right, String why,
			Point point) {
	}

	/** @param question counted from 0 */
	record QuickAnswer(int question, int choice) {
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

	/**
	 * @param total what counted, with the attacks if there were any
	 * @param score of the design alone
	 * @param attacked null without attacks
	 */
	record Side(Design design, int total, Score score, Overall overall, List<Second> timeline, Attacked attacked) {
	}

	/**
	 * How a design did in the test with the attacks.
	 *
	 * @param points for surviving, of {@code most}
	 */
	record Attacked(List<Hit> hits, double points, int most, Overall overall, List<Second> timeline) {
	}

	/**
	 * @param node null for one that hit the traffic
	 * @param survived share of requests that got a good answer meanwhile
	 */
	record Hit(Effect effect, String node, int from, int to, double survived) {
	}

	/**
	 * @param you null if the player submitted nothing
	 * @param opponent null if they submitted nothing
	 * @param badge earned with this match, null if none was
	 * @param crate the Supply Crate this match earned, null if it earned none
	 * @param rating null in Casual
	 */
	record MatchResult(Outcome outcome, Reason reason, Side you, Side opponent, String lesson,
			Level.Source source, String badge, Crate crate, RatingChange rating) {
	}

	/** @param arenaAfter where the next match is */
	record RatingChange(int before, int after, int arenaBefore, int arenaAfter) {
	}

	private final Cases cases;

	private final Components components;

	private final Engine engine;

	private final Reviewer reviewer;

	private final Balance balance;

	private final Matches matches;

	private final Crates crates;

	private final Guests guests;

	private final Opponents opponents;

	private final Matchmaker matchmaker;

	private final Referee referee;

	private final QuickFire quickFire;

	private final Attacks attacks;

	private final Live live;

	private final JsonMapper json;

	MatchController(Cases cases, Components components, Engine engine, Reviewer reviewer, Balance balance, Matches matches, Crates crates,
			Guests guests, Opponents opponents, Matchmaker matchmaker, Referee referee, QuickFire quickFire, Attacks attacks, Live live, JsonMapper json) {
		this.cases = cases;
		this.components = components;
		this.engine = engine;
		this.reviewer = reviewer;
		this.balance = balance;
		this.matches = matches;
		this.crates = crates;
		this.guests = guests;
		this.opponents = opponents;
		this.matchmaker = matchmaker;
		this.referee = referee;
		this.quickFire = quickFire;
		this.attacks = attacks;
		this.live = live;
		this.json = json;
	}

	@GetMapping
	Lobby lobby(@PathVariable Mode mode, HttpServletRequest request) {
		mayPlay(mode);
		Balance.Casual rules = balance.casual();
		int search = balance.live().searchSeconds();
		int grace = balance.live().graceSeconds();
		Optional<UUID> guest = guests.find(request);
		Open open = guest.flatMap(referee::open).orElse(null); // first, because this ends a match that is out of time
		Missed missed = guest.flatMap(player -> matches.missed(player, mode)).orElse(null);
		Open crate = guest.flatMap(crates::waiting).orElse(null);
		if (mode == Mode.CASUAL) {
			return new Lobby(open, missed, crate, search, grace, rules.readSeconds(), 0, 0, rules.buildSeconds(), rules.tests(), rules.tieWithin(), 0, 0, null);
		}
		Balance.Ranked ranked = balance.ranked();
		Arena arena = matches.arena(guest.orElseThrow());
		Standing standing = new Standing(matches.rating(guest.orElseThrow()), arena.number(),
				arena.number() == ranked.arenas().size() ? null : (Integer) ranked.arena(arena.number() + 1).fromRating(),
				arena.number() == 1 ? null : (Integer) ranked.leaveAt(arena), clearFirst(guest.orElseThrow()));
		return new Lobby(open, missed, crate, search, grace, rules.readSeconds(), arena.picks(), ranked.pickSeconds(), arena.buildSeconds(), arena.tests(),
				rules.tieWithin(), arena.attacks(), balance.attacks().chooseSeconds(), standing);
	}

	private static void mayPlay(Mode mode) {
		if (mode == Mode.RANKED) {
			Guests.mustBeSignedIn();
		}
	}

	/** The Solo level this player has to clear before Ranked, or null. */
	private LevelName clearFirst(UUID player) {
		Level needed = opponents.clearFirst(player);
		return needed == null ? null : new LevelName(needed.id(), needed.number());
	}

	/** Comes before a search, which cannot answer with a reason or a cookie. @return the match this player is in, null if there is none */
	record Joined(Open open) {
	}

	@PostMapping(path = "/join", consumes = MediaType.APPLICATION_JSON_VALUE)
	Joined join(@PathVariable Mode mode, HttpServletRequest request, HttpServletResponse response) {
		mayPlay(mode);
		UUID guest = guests.findOrCreate(request, response);
		Optional<Open> open = referee.open(guest);
		if (open.isEmpty()) {
			mustBeFree(guest, mode);
		}
		return new Joined(open.orElse(null));
	}

	private void mustBeFree(UUID guest, Mode mode) {
		opponents.mustBeOpen(guest, mode);
		if (matchmaker.isElsewhere(guest, mode)) {
			throw new Refused("searching", "You are looking for a match in another tab. Stop that one first.");
		}
	}

	UUID maySearch(Mode mode, HttpServletRequest request) {
		mayPlay(mode);
		UUID guest = guests.find(request).orElseThrow(() -> new Refused("not_joined", "Start from the lobby."));
		mustBeFree(guest, mode);
		return guest;
	}

	/** Starts against a saved design or a bot at once, without a search. Or goes on with the match this player is in. */
	@PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
	Open start(@PathVariable Mode mode, HttpServletRequest request, HttpServletResponse response) {
		mayPlay(mode);
		UUID guest = guests.findOrCreate(request, response);
		return referee.open(guest).orElseGet(() -> {
			opponents.mustBeOpen(guest, mode);
			return opponents.fallback(guest, mode, () -> true).orElseThrow();
		});
	}

	@GetMapping("/{id}")
	MatchView show(@PathVariable Mode mode, @PathVariable UUID id, HttpServletRequest request) {
		return view(find(mode, id, request));
	}

	/** What could be better about the player's design. Apart from the result, because it takes many runs and nobody should wait for their score. */
	@GetMapping("/{id}/review")
	Review review(@PathVariable Mode mode, @PathVariable UUID id, HttpServletRequest request) {
		Match match = find(mode, id, request);
		if (phase(match) != Phase.OVER || match.design() == null) {
			throw new Refused("no_review", "There is a review once the match is over, for a design that was submitted.");
		}
		Design design = saved(match.design());
		Problem complete = level(match).complete();
		return reviewer.review(design, complete, match.seed(), engine.run(design, complete, match.seed()));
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
			throw phase(now) == Phase.BUILD || phase(now) == Phase.WAIT ? new Refused("picks_final", "Picking is over. Build with the parts you have.") : refusal(now);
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
		if (match.toBuildMs() <= 0 || match.isOver()) {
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
		live.changed(match);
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
		Mistake mistake = Mistake.of(reviewer.bottleneck(result, level.complete()), design);
		if (!referee.submit(match, design, result.score().total(), result.overall().cost(), mistake)) {
			throw refusal(find(mode, id, request));
		}
		live.changed(match);
		return view(find(mode, id, request));
	}

	/**
	 * Keeps what the player has chosen so far, so it is still there after a reload. When the time is up, that counts, and what
	 * is missing is drawn. Being ready is final, and sending the same again then does no harm.
	 */
	@PostMapping("/{id}/attack")
	MatchView attack(@PathVariable Mode mode, @PathVariable UUID id, @RequestBody Chosen chosen, HttpServletRequest request) {
		Match match = find(mode, id, request);
		boolean attacking = phase(match) == Phase.ATTACK;
		if (!attacking && !match.attacked()) {
			throw match.isOver() ? refusal(match) : new Refused("no_attacks", "It is not the time to attack.");
		}
		int most = referee.count(match);
		List<Attack> wanted = chosen.attacks();
		if (wanted == null || wanted.size() > most || new HashSet<>(wanted).size() < wanted.size() || (chosen.ready() && wanted.size() < most)
				|| !attacks.on(matches.design(match.opponentDesign())).containsAll(wanted)) {
			throw new Refused(HttpStatus.UNPROCESSABLE_CONTENT, "bad_attacks", "Choose " + most + " different attacks on the other design.");
		}
		boolean taken = attacking && referee.attack(match, wanted, chosen.ready());
		Match now = find(mode, id, request);
		if (!taken && !(now.attacksReady() && matches.attacks(now.attacks()).equals(wanted))) {
			throw new Refused("attacks_final", "Your attacks are final.");
		}
		if (chosen.ready()) {
			live.changed(now);
		}
		else {
			live.changedFor(now); // the opponent only gets to know when they are final, and never which
		}
		return view(now);
	}

	/** The first answer to a question is final. A second one changes nothing, so sending it again does no harm. */
	@PostMapping("/{id}/answer")
	MatchView answer(@PathVariable Mode mode, @PathVariable UUID id, @RequestBody QuickAnswer answer, HttpServletRequest request) {
		Match match = find(mode, id, request);
		if (phase(match) != Phase.QUICK) {
			throw match.isOver() ? refusal(match) : new Refused("no_quick", "There is no question to answer now.");
		}
		Balance.Quick rules = balance.quick();
		if (answer.question() < 0 || answer.question() >= rules.questions()
				|| answer.choice() < 0 || answer.choice() >= quickFire.ask(matches.questions(match).get(answer.question()), match.seed()).options().size()) {
			throw new Refused(HttpStatus.UNPROCESSABLE_CONTENT, "bad_answer", "Choose one of the answers.");
		}
		boolean taken = matches.answerQuick(match, answer.question(), answer.choice(), quickFire.opensAfterSeconds(answer.question()), rules.answerSeconds());
		Match now = find(mode, id, request);
		if (!taken && !matches.answers(now.answers()).containsKey(answer.question())) {
			throw new Refused("not_open", "This question is not open.");
		}
		live.changedFor(now); // not the opponent, who may only know once the question is closed
		return view(now);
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

	Match find(Mode mode, UUID id, HttpServletRequest request) {
		mayPlay(mode);
		return guests.find(request)
			.flatMap(guest -> referee.find(guest, id))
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
		if (match.isQuick()) {
			return Phase.QUICK;
		}
		if (match.isAttacking()) {
			return Phase.ATTACK;
		}
		if (match.toBuildMs() <= 0) {
			return match.design() == null ? Phase.BUILD : Phase.WAIT;
		}
		return match.hasPicking() && match.toPickMs() <= 0 ? Phase.PICK : Phase.READ;
	}

	/** Matches from before Phase 4 did not keep what decided them, but it follows from the rest. */
	private Reason reason(Match match) {
		if (match.reason() != null) {
			return Reason.valueOf(match.reason());
		}
		return match.design() == null ? Reason.TIME
				: Verdict.of(match.score(), match.cost(), match.opponentScore(), match.opponentCost(), balance.casual().tieWithin()).reason();
	}

	private static Refused refusal(Match now) {
		if (now.isOver()) {
			return new Refused("over", "This match is over.");
		}
		return switch (phase(now)) {
			case READ -> new Refused("reading", "Read the case first. " + (now.hasPicking() ? "Picking" : "Building") + " starts in a moment.");
			case PICK -> new Refused("picking", "Pick your parts first. Building starts in a moment.");
			case WAIT, ATTACK, QUICK -> new Refused("submitted", "Your design is in. It is final.");
			default -> new Refused("no_tests", "You have no tests left. Submit when you are ready.");
		};
	}

	private MatchView view(Match match) {
		Phase phase = phase(match);
		// The review stays with the player's own parts, but the page also draws the other design.
		boolean both = phase == Phase.OVER || phase == Phase.ATTACK;
		Level shown = both ? fullLevel(match) : level(match);
		if (both && (usesVariant(match.design()) || usesVariant(match.opponentDesign()))) {
			shown = opponents.withVariant(shown);
		}
		long msLeft = switch (phase) {
			case READ -> match.hasPicking() ? match.toPickMs() : match.toBuildMs();
			case PICK -> match.toBuildMs();
			case BUILD, WAIT -> Math.max(0, match.toEndMs());
			case ATTACK -> Math.max(0, balance.attacks().chooseSeconds() * 1000L - match.attackMs());
			case QUICK -> quickFire.step(match.quickMs()).msLeft();
			case OVER -> 0;
		};
		Picking picking = match.hasPicking() ? new Picking(most(match), pool(fullLevel(match)), picks(match),
				crates.hasOpened(match.guestId()) ? variant() : null) : null;
		return new MatchView(match.id(), phase, msLeft, match.goneMs() == null, match.testsLeft(), match.rating(), match.arena(), picking,
				opponent(match, phase), LevelView.of(shown, components, null), phase == Phase.WAIT || phase == Phase.ATTACK ? saved(match.design()) : null, attack(match, phase), quick(match),
				phase == Phase.OVER ? result(match, level(match)) : null);
	}

	private AttackPhase attack(Match match, Phase phase) {
		if (phase != Phase.ATTACK) {
			return null;
		}
		Design theirs = saved(match.opponentDesign());
		return new AttackPhase(referee.count(match), balance.attacks().points(), theirs, attacks.on(theirs), matches.attacks(match.attacks()), match.attacksReady());
	}

	/** An open question is there without its answer, or anything that the opponent did with it. */
	private Quick quick(Match match) {
		if (!match.isQuick()) {
			return null;
		}
		Map<Integer, Reply> yours = matches.answers(match.answers());
		Map<Integer, Reply> theirs = matches.answers(match.isLive() && !match.isOver() ? matches.seen(match.rivalMatch()).answers() : match.opponentAnswers());
		Step step = match.isOver() ? new Step(balance.quick().questions() - 1, false, 0) : quickFire.step(match.quickMs());
		List<String> ids = matches.questions(match);
		List<QuickQuestion> asked = new ArrayList<>();
		for (int i = 0; i <= step.question(); i++) {
			Asked question = quickFire.ask(ids.get(i), match.seed());
			Reply mine = yours.get(i);
			Integer choice = mine == null ? null : (Integer) mine.choice();
			if (question != null && i == step.question() && step.open()) {
				asked.add(new QuickQuestion(question.question(), question.options(), choice, null, null, null, null, null, null));
			}
			else if (question != null) {
				Reply other = theirs.get(i);
				asked.add(new QuickQuestion(question.question(), question.options(), choice, other == null ? null : (Integer) other.choice(),
						mine == null ? null : (Integer) mine.ms(), other == null ? null : (Integer) other.ms(), question.right(), question.why(),
						QuickFire.point(question.right(), mine, other)));
			}
		}
		return new Quick(match.score(), match.opponentScore(), balance.quick().questions(), step.open(), asked);
	}

	/** Worked out again from the saved designs, which always gives the same. */
	private MatchResult result(Match match, Level level) {
		Design theirs = match.opponentDesign() == null ? null : saved(match.opponentDesign());
		Side opponent = theirs == null ? null
				: side(match, theirs, engine.run(theirs, level.complete(), match.seed()), match.opponentScore(), match.attacks(), level);
		Side you = null;
		if (match.design() != null) {
			Design design = saved(match.design());
			Result result = engine.run(design, level.complete(), match.seed());
			you = side(match, design, result, match.score(), match.opponentAttacks(), level);
		}
		return new MatchResult(Outcome.valueOf(match.outcome()), reason(match), you, opponent, level.lesson(), level.source(), badge(match),
				crates.openedFrom(match.id()).map(opened -> new Crate(opened ? variant() : null)).orElse(null), ratingChange(match));
	}

	private Side side(Match match, Design design, Result result, int total, String against, Level level) {
		Attacked attacked = null;
		if (match.attacked()) {
			List<Attack> all = matches.attacks(against);
			Result run = attacks.run(design, level.complete(), match.seed(), all);
			List<Hit> hits = new ArrayList<>();
			for (int i = 0; i < all.size(); i++) {
				int from = attacks.from(i, level.seconds());
				hits.add(new Hit(all.get(i).effect(), all.get(i).node(), from, from + balance.attacks().lastsSeconds(), attacks.survived(run, i)));
			}
			attacked = new Attacked(hits, attacks.points(run), balance.attacks().points(), run.overall(), run.timeline());
		}
		return new Side(design, total, result.score(), result.overall(), result.timeline(), attacked);
	}

	private RatingChange ratingChange(Match match) {
		if (match.rating() == null) {
			return null;
		}
		int after = match.rating() + match.ratingChange();
		return new RatingChange(match.rating(), after, match.homeArena(), balance.ranked().arenaAt(match.homeArena(), after).number());
	}

	private String badge(Match match) {
		if (!match.countsForCasual() || match.design() == null || !Outcome.WIN.name().equals(match.outcome())) {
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

	private Opponent opponent(Match match, Phase phase) {
		if (!match.isLive() || phase == Phase.OVER) {
			return new Opponent(match.opponent(), status(match, phase), match.opponentRating(), null);
		}
		Seen seen = matches.seen(match.rivalMatch());
		if (seen.goneMs() != null && !isArriving(match, phase, seen.goneMs())) {
			return new Opponent(match.opponent(), Status.AWAY, match.opponentRating(), Math.max(0, balance.live().graceSeconds() * 1000L - seen.goneMs()));
		}
		Status status = switch (phase) {
			case READ -> Status.READING;
			case PICK -> Status.PICKING;
			case QUICK -> Status.ANSWERING;
			case ATTACK -> seen.attacksReady() ? Status.DONE : Status.ATTACKING;
			default -> seen.in() ? Status.DONE
					: seen.testedMs() != null && seen.testedMs() < balance.casual().testingSeconds() * 1000L ? Status.TESTING : Status.BUILDING;
		};
		return new Opponent(match.opponent(), status, match.opponentRating(), null);
	}

	/** A match begins before either page has connected, and nobody is away because of that. Whoever was there already and left is. */
	private boolean isArriving(Match match, Phase phase, long goneMs) {
		if (phase != Phase.READ) {
			return false;
		}
		long begunMs = balance.casual().readSeconds() * 1000L - (match.hasPicking() ? match.toPickMs() : match.toBuildMs());
		return goneMs >= begunMs && begunMs < balance.live().askSeconds() * 1000L;
	}

	/** What an opponent who is not live seems to be doing. The seed decides when, so it is the same after a reload. */
	private Status status(Match match, Phase phase) {
		if (match.isChallenge()) {
			return Status.DONE; // the player knows that this design was there before
		}
		if (phase == Phase.QUICK) {
			return Status.ANSWERING;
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
		int tests = match.arena() == null ? rules.tests() : balance.ranked().arena(match.arena()).tests();
		for (int test = 1; test <= tests; test++) {
			double from = done * test / (tests + 1);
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
