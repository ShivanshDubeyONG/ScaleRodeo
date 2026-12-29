package game.play;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import game.engine.Balance;
import game.engine.Components;
import game.engine.Design;
import game.engine.DesignCheck;
import game.engine.Engine;
import game.engine.Result;
import game.play.Accounts.Shown;
import game.play.Errors.Refused;
import game.play.FriendController.Name;
import game.play.Friends.Relation;
import game.play.Matches.Answer;
import game.play.Matches.Kind;
import game.play.Matches.Open;
import game.play.Matches.Rival;
import game.play.Matches.Shared;
import game.problem.Cases;
import game.problem.Level;
import game.problem.Mode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

/**
 * A finished Casual match as a challenge: a friend gets the same case with the same seed, against the design from that match.
 * The id of the match is the link, so only whom its player gave it to knows it. Open to guests, like Casual. Nothing is rated.
 */
@RestController
@RequestMapping("/api/challenge/{id}")
class ChallengeController {

	/** What a guest is called in someone else's match. */
	private static final String NAMELESS = "A friend";

	/**
	 * Tells nothing about the case or the design.
	 *
	 * @param from null for a guest
	 * @param played this player's own match for it, null if there is none yet
	 * @param answers how it went for others, only for whoever made the challenge. Their outcomes, not the maker's
	 */
	record ChallengeView(String from, boolean yours, UUID played, int buildSeconds, int tests, List<Answer> answers) {
	}

	private final Matches matches;

	private final Referee referee;

	private final Guests guests;

	private final Accounts accounts;

	private final Friends friends;

	private final Cases cases;

	private final Components components;

	private final Engine engine;

	private final Balance balance;

	private final JsonMapper json;

	ChallengeController(Matches matches, Referee referee, Guests guests, Accounts accounts, Friends friends, Cases cases, Components components,
			Engine engine, Balance balance, JsonMapper json) {
		this.matches = matches;
		this.referee = referee;
		this.guests = guests;
		this.accounts = accounts;
		this.friends = friends;
		this.cases = cases;
		this.components = components;
		this.engine = engine;
		this.balance = balance;
		this.json = json;
	}

	@GetMapping
	ChallengeView show(@PathVariable UUID id, HttpServletRequest request) {
		Shared shared = find(id);
		Optional<UUID> player = guests.find(request);
		boolean yours = player.filter(shared.guestId()::equals).isPresent();
		return new ChallengeView(shared.name(), yours, player.flatMap(guest -> matches.answer(guest, id)).orElse(null),
				balance.casual().buildSeconds(), balance.casual().tests(), yours ? matches.answers(id) : List.of());
	}

	/** Once for each player, because after it they have seen the other design. */
	@PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
	Open play(@PathVariable UUID id, HttpServletRequest request, HttpServletResponse response) {
		Shared shared = find(id);
		UUID guest = guests.findOrCreate(request, response);
		if (guest.equals(shared.guestId())) {
			throw new Refused("yours", "This is your own challenge. Send the link to a friend.");
		}
		Optional<Open> open = referee.open(guest); // first, because this ends a match that is out of time
		Optional<UUID> answer = matches.answer(guest, id);
		if (answer.isPresent() && open.map(Open::match).equals(answer)) {
			return open.get();
		}
		if (answer.isPresent()) {
			throw new Refused("played", "You have played this one already.");
		}
		if (open.isPresent()) {
			throw new Refused("in_match", "You are in another match. Finish that one first.");
		}
		Design design = design(shared);
		Result result = engine.run(design, level(shared).orElseThrow().complete(), shared.seed());
		return matches.start(guest, Mode.CASUAL, shared.caseId(), shared.seed(), null, null, new Rival(
				Kind.CHALLENGE, shared.name() == null ? NAMELESS : shared.name(), null, design, result.score().total(), result.overall().cost(), null, id));
	}

	/** Puts it on a friend's list. */
	@PostMapping(path = "/send", consumes = MediaType.APPLICATION_JSON_VALUE)
	ChallengeView send(@PathVariable UUID id, @RequestBody Name to, HttpServletRequest request) {
		UUID me = Guests.mustBeSignedIn().guestId();
		if (!find(id).guestId().equals(me)) {
			throw new Refused("not_yours", "Only the player of that match can send it.");
		}
		Shown friend = accounts.named(to.name());
		if (friends.relation(me, friend.guestId()) != Relation.FRIENDS) {
			throw new Refused("not_friends", "You can only send it to a friend. A link works for everyone.");
		}
		friends.send(id, friend.guestId());
		return show(id, request);
	}

	private Shared find(UUID id) {
		return matches.shared(id)
			.filter(shared -> level(shared).filter(level -> DesignCheck.all(design(shared), level.known(), components).isEmpty()).isPresent())
			.orElseThrow(() -> new Refused(HttpStatus.NOT_FOUND, "no_challenge", "This challenge is not there, or it no longer works."));
	}

	/** Empty if the case has been taken out since. */
	private Optional<Level> level(Shared shared) {
		return cases.find(Mode.CASUAL, shared.caseId());
	}

	private Design design(Shared shared) {
		return json.readValue(shared.design(), Design.class);
	}
}
