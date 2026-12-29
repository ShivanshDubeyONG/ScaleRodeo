package game.play;

import java.util.UUID;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import game.play.Matches.Match;
import game.problem.Mode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** The live connections. They are ordinary requests until here, so who is asking is checked like everywhere else. */
@RestController
@RequestMapping("/api/live/{mode:casual|ranked}")
class LiveController {

	private final MatchController play;

	private final Matchmaker matchmaker;

	private final Live live;

	private final Sockets sockets;

	LiveController(MatchController play, Matchmaker matchmaker, Live live, Sockets sockets) {
		this.play = play;
		this.matchmaker = matchmaker;
		this.live = live;
		this.sockets = sockets;
	}

	/** Searching for an opponent. The only message is the mode and id of the match, and closing it stops the search. */
	@GetMapping
	void search(@PathVariable Mode mode, HttpServletRequest request, HttpServletResponse response) {
		UUID guest = play.maySearch(mode, request);
		sockets.accept(request, response, line -> matchmaker.join(guest, mode, line), line -> matchmaker.leave(guest, line));
	}

	/** Being at a match. A message means that something has changed, whatever it says. */
	@GetMapping("/{id}")
	void attend(@PathVariable Mode mode, @PathVariable UUID id, HttpServletRequest request, HttpServletResponse response) {
		Match match = play.find(mode, id, request);
		sockets.accept(request, response, line -> live.opened(match, line), line -> live.closed(match, line));
	}
}
