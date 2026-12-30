package game.play;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import game.engine.Balance;
import game.play.Accounts.Shown;
import game.play.Errors.Refused;
import game.play.Friends.Relation;
import game.play.Matches.Recent;
import game.play.Players.Player;
import game.play.Verdict.Outcome;
import game.problem.Levels;
import game.problem.Mode;

/** A player's own profile, and those of others as far as they allow it. */
@RestController
class ProfileController {

	/**
	 * A private profile has a name and nothing else, except for its owner and their friends.
	 *
	 * @param college its name, null if none is chosen
	 * @param ranked null without a finished Ranked match
	 * @param mistakes only in a player's own, whatever they show to others
	 * @param settings only in a player's own
	 */
	record ProfileView(String name, Relation relation, boolean hidden, String college, Progress progress, Ranked ranked, List<Played> recent,
			Mistakes mistakes, Settings settings) {
	}

	record Ranked(int rating, int arena) {
	}

	/**
	 * @param id only in a player's own profile, because it opens the match and works as a challenge
	 * @param score null if nothing was submitted in time
	 */
	record Played(UUID id, Mode mode, String opponent, Outcome outcome, Integer score, Integer opponentScore, int ratingChange) {
	}

	record Settings(String college, List<Colleges.College> colleges) {
	}

	/** @param college an id from the list, null for none */
	record Wanted(boolean hidden, String college) {
	}

	private final Accounts accounts;

	private final Friends friends;

	private final Colleges colleges;

	private final Attempts attempts;

	private final Levels levels;

	private final Matches matches;

	private final Referee referee;

	private final Balance balance;

	ProfileController(Accounts accounts, Friends friends, Colleges colleges, Attempts attempts, Levels levels, Matches matches, Referee referee, Balance balance) {
		this.accounts = accounts;
		this.friends = friends;
		this.colleges = colleges;
		this.attempts = attempts;
		this.levels = levels;
		this.matches = matches;
		this.referee = referee;
		this.balance = balance;
	}

	@GetMapping("/api/profile")
	ProfileView own() {
		Player player = Guests.signedIn().orElseThrow(() -> new Refused(HttpStatus.UNAUTHORIZED, "signed_out", "Sign in to see your profile."));
		return view(accounts.get(player.guestId()), Relation.YOU);
	}

	@GetMapping("/api/players/{name}")
	ProfileView other(@PathVariable String name) {
		UUID me = Guests.mustBeSignedIn().guestId();
		Shown player = accounts.named(name);
		return view(player, friends.relation(me, player.guestId()));
	}

	@PostMapping(path = "/api/profile", consumes = MediaType.APPLICATION_JSON_VALUE)
	ProfileView change(@RequestBody Wanted wanted) {
		UUID me = Guests.mustBeSignedIn().guestId();
		if (wanted.college() != null && colleges.nameOf(wanted.college()) == null) {
			throw new Refused(HttpStatus.UNPROCESSABLE_CONTENT, "bad_college", "Choose a college from the list.");
		}
		accounts.change(me, wanted.hidden(), wanted.college());
		return own();
	}

	private ProfileView view(Shown player, Relation relation) {
		boolean own = relation == Relation.YOU;
		if (player.hidden() && !own && relation != Relation.FRIENDS) {
			return new ProfileView(player.name(), relation, true, null, null, null, List.of(), null, null);
		}
		UUID id = player.guestId();
		referee.open(id); // ends a match that is out of time, so its loss is in here
		Progress progress = Progress.of(balance.progress(), levels.all(), attempts.best(id), matches.casualWins(id));
		Ranked ranked = matches.hasRating(id) ? new Ranked(matches.rating(id), matches.arena(id).number()) : null;
		return new ProfileView(player.name(), relation, player.hidden(), colleges.nameOf(player.college()), progress, ranked,
				matches.recent(id).stream().map(match -> played(match, own)).toList(),
				own ? Mistakes.of(matches.mistakes(id), balance.social().mistakes()) : null, own ? new Settings(player.college(), colleges.all()) : null);
	}

	private static Played played(Recent match, boolean own) {
		return new Played(own ? match.id() : null, match.mode(), match.opponent(), match.outcome(), match.score(), match.opponentScore(),
				match.ratingChange());
	}
}
