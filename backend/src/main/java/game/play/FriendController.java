package game.play;

import java.util.List;
import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import game.play.Accounts.Shown;
import game.play.Errors.Refused;
import game.play.Friends.Challenge;
import game.play.Friends.Other;
import game.play.Matches.Row;

/** Friends and leaderboards. Both need an account. */
@RestController
class FriendController {

	record Name(String name) {
	}

	/**
	 * @param players friends and open requests
	 * @param challenges from friends, not taken up yet
	 */
	record FriendsView(List<Other> players, List<Challenge> challenges) {
	}

	/**
	 * @param hidden whether this player's own profile is private, which keeps it off every board but the one of friends
	 * @param college the name of this player's, null if none is chosen
	 */
	record BoardView(List<Row> rows, boolean hidden, String college) {
	}

	private final Friends friends;

	private final Accounts accounts;

	private final Matches matches;

	private final Referee referee;

	private final Colleges colleges;

	FriendController(Friends friends, Accounts accounts, Matches matches, Referee referee, Colleges colleges) {
		this.friends = friends;
		this.accounts = accounts;
		this.matches = matches;
		this.referee = referee;
		this.colleges = colleges;
	}

	@GetMapping("/api/friends")
	FriendsView show() {
		UUID me = Guests.mustBeSignedIn().guestId();
		return new FriendsView(friends.all(me), friends.challenges(me));
	}

	@PostMapping(path = "/api/friends", consumes = MediaType.APPLICATION_JSON_VALUE)
	FriendsView add(@RequestBody Name wanted) {
		UUID me = Guests.mustBeSignedIn().guestId();
		UUID other = accounts.named(wanted.name()).guestId();
		if (other.equals(me)) {
			throw new Refused("yourself", "That is your own name.");
		}
		friends.add(me, other);
		return show();
	}

	@PostMapping(path = "/api/friends/remove", consumes = MediaType.APPLICATION_JSON_VALUE)
	FriendsView remove(@RequestBody Name wanted) {
		UUID me = Guests.mustBeSignedIn().guestId();
		friends.remove(me, accounts.named(wanted.name()).guestId());
		return show();
	}

	@GetMapping("/api/leaderboard/{board:global|friends|college}")
	BoardView board(@PathVariable Board board) {
		Shown me = accounts.get(Guests.mustBeSignedIn().guestId());
		referee.settleLateRanked();
		return new BoardView(matches.board(board, me.guestId()), me.hidden(), colleges.nameOf(me.college()));
	}
}
