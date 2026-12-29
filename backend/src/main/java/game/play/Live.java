package game.play;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import game.play.Matches.Match;
import game.play.Sockets.Line;

/**
 * Who is at their match right now, and telling them when something has changed. A player is there as long as one of their tabs
 * is connected. {@link Referee} decides what being away means.
 */
@Component
class Live {

	private static final String CHANGED = "changed";

	private final Sockets sockets;

	private final Matches matches;

	private final Referee referee;

	/** Connections for each player's match. Only here while there are any. */
	private final Map<UUID, Set<Line>> there = new ConcurrentHashMap<>();

	/** When to look at a match again, by the side that something happened on. */
	private final Map<UUID, ScheduledFuture<?>> next = new ConcurrentHashMap<>();

	Live(Sockets sockets, Matches matches, Referee referee) {
		this.sockets = sockets;
		this.matches = matches;
		this.referee = referee;
	}

	@EventListener(ApplicationReadyEvent.class)
	void goOn() {
		matches.allGone().forEach(this::watch);
	}

	void opened(Match match, Line line) {
		referee.settle(match.id()); // first, or someone who comes back too late would be let in
		there.compute(match.id(), (id, lines) -> {
			Set<Line> now = lines == null ? ConcurrentHashMap.newKeySet() : lines;
			now.add(line);
			matches.here(id, true);
			return now;
		});
		changed(match);
	}

	void closed(Match match, Line line) {
		there.computeIfPresent(match.id(), (id, lines) -> {
			lines.remove(line);
			if (!lines.isEmpty()) {
				return lines;
			}
			matches.here(id, false);
			return null;
		});
		changed(match);
	}

	/** After anything that the other player or another tab may want to know. */
	void changed(Match match) {
		watch(match.id());
		signal(match.id());
		if (match.rivalMatch() != null) {
			signal(match.rivalMatch());
		}
	}

	/** Only for this player's own tabs. */
	void changedFor(Match match) {
		signal(match.id());
	}

	private void signal(UUID match) {
		there.getOrDefault(match, Set.of()).forEach(line -> line.send(CHANGED));
	}

	/** Does what is due in this match now, and again when the next thing is. */
	void watch(UUID id) {
		Long ms = referee.settle(id);
		next.compute(id, (match, before) -> {
			if (before != null) {
				before.cancel(false);
			}
			return ms == null ? null : sockets.later(ms + 20, () -> look(id));
		});
	}

	private void look(UUID id) {
		watch(id);
		matches.sides(id).forEach(this::signal);
	}
}
