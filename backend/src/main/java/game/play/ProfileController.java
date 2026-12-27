package game.play;

import java.util.List;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import game.engine.Balance;
import game.engine.InvalidDesignException.Issue;
import game.play.Errors.Rejection;
import game.play.Players.Player;
import game.problem.Levels;

/** The profile of whoever is signed in. There is no way to ask for someone else's. */
@RestController
class ProfileController {

	record ProfileView(String name, Progress progress) {
	}

	private final Attempts attempts;

	private final Levels levels;

	private final Matches matches;

	private final Balance balance;

	ProfileController(Attempts attempts, Levels levels, Matches matches, Balance balance) {
		this.attempts = attempts;
		this.levels = levels;
		this.matches = matches;
		this.balance = balance;
	}

	@GetMapping("/api/profile")
	ResponseEntity<?> show() {
		Optional<Player> player = Guests.signedIn();
		if (player.isEmpty()) {
			return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
				.body(new Rejection(List.of(new Issue("signed_out", "Sign in to see your profile."))));
		}
		Progress progress = Progress.of(balance.progress(), levels.all(), attempts.best(player.get().guestId()),
				matches.casualWins(player.get().guestId()));
		return ResponseEntity.ok(new ProfileView(player.get().name(), progress));
	}
}
