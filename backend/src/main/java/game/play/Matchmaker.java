package game.play;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ScheduledFuture;

import org.springframework.stereotype.Component;

import game.engine.Balance;
import game.play.Matches.Open;
import game.play.Matches.Player;
import game.play.Sockets.Line;
import game.problem.Mode;

/**
 * The search for a live opponent. Whoever is searching has a connection open, and closing it is leaving. Players wait in
 * memory, because a search only lasts seconds and a restart closes the connections too. The database has the last word on
 * whether someone is in a match already.
 */
@Component
class Matchmaker {

	private static final class Waiting {

		private final Player player;

		private final Mode mode;

		private final int strength;

		/** One for each tab. */
		private final Set<Line> lines = new HashSet<>();

		private ScheduledFuture<?> fallback;

		private Waiting(Player player, Mode mode, int strength) {
			this.player = player;
			this.mode = mode;
			this.strength = strength;
		}
	}

	private final Balance.Live rules;

	private final Sockets sockets;

	private final Matches matches;

	private final Referee referee;

	private final Opponents opponents;

	private final Live live;

	/** Everyone who is searching. A player is taken out before anything is done for them, so nobody is found twice. */
	private final Map<UUID, Waiting> waiting = new HashMap<>();

	/** Taken out, and about to get a match. */
	private final Set<Waiting> taken = new HashSet<>();

	Matchmaker(Balance balance, Sockets sockets, Matches matches, Referee referee, Opponents opponents, Live live) {
		this.rules = balance.live();
		this.sockets = sockets;
		this.matches = matches;
		this.referee = referee;
		this.opponents = opponents;
		this.live = live;
	}

	/** Whether this player is searching in the other mode. */
	synchronized boolean isElsewhere(UUID guest, Mode mode) {
		Waiting found = waiting.get(guest);
		return found != null && found.mode != mode;
	}

	void join(UUID guest, Mode mode, Line line) {
		Player player = opponents.player(guest, mode);
		join(new Waiting(player, mode, mode == Mode.RANKED ? player.rating() : matches.skill(guest)), Set.of(line));
	}

	private void join(Waiting mine, Set<Line> lines) {
		Waiting other;
		synchronized (this) {
			Waiting before = waiting.get(mine.player.guest());
			if (before != null) {
				before.lines.addAll(lines);
				return;
			}
			mine.lines.addAll(lines);
			int within = mine.mode == Mode.RANKED ? rules.ratingWithin() : rules.skillWithin();
			other = waiting.values()
				.stream()
				.filter(each -> each.mode == mine.mode && apart(each, mine) <= within)
				.min(Comparator.comparingInt(each -> apart(each, mine)))
				.orElse(null);
			if (other == null) {
				waiting.put(mine.player.guest(), mine);
				mine.fallback = sockets.later(rules.searchSeconds() * 1000L, () -> giveUp(mine));
				return;
			}
			take(other);
			taken.add(mine);
		}
		sockets.now(() -> meet(other, mine));
	}

	private static int apart(Waiting one, Waiting other) {
		return Math.abs(one.strength - other.strength);
	}

	/** @return false if they are gone already */
	private boolean take(Waiting one) {
		if (!waiting.remove(one.player.guest(), one)) {
			return false;
		}
		one.fallback.cancel(false);
		taken.add(one);
		return true;
	}

	synchronized void leave(UUID guest, Line line) {
		Waiting mine = waiting.get(guest);
		if (mine != null && mine.lines.remove(line) && mine.lines.isEmpty()) {
			waiting.remove(guest);
			mine.fallback.cancel(false);
		}
		taken.forEach(each -> each.lines.remove(line));
	}

	/** Nobody came. */
	private void giveUp(Waiting mine) {
		synchronized (this) {
			if (!take(mine)) {
				return;
			}
		}
		try {
			Optional<Open> match = referee.open(mine.player.guest()).or(() -> opponents.fallback(mine.player.guest(), mine.mode, () -> isThere(mine)));
			match.ifPresent(found -> tell(mine, found));
		}
		finally {
			dismiss(mine);
		}
	}

	private void meet(Waiting one, Waiting other) {
		List<Waiting> both = List.of(one, other);
		try {
			Optional<List<UUID>> ids = opponents.live(one.player, other.player, one.mode);
			if (ids.isPresent() && !both.stream().allMatch(this::isThere)) {
				matches.undo(ids.get()); // someone stopped searching in this moment, and nobody has been told yet
				ids = Optional.empty();
			}
			if (ids.isPresent()) {
				live.watch(ids.get().getFirst());
				for (int i = 0; i < 2; i++) {
					tell(both.get(i), new Open(ids.get().get(i), one.mode));
				}
				return;
			}
			for (Waiting each : both) {
				referee.open(each.player.guest()).ifPresentOrElse(open -> tell(each, open), () -> again(each));
			}
		}
		finally {
			both.forEach(this::dismiss);
		}
	}

	private synchronized boolean isThere(Waiting one) {
		return !one.lines.isEmpty();
	}

	/** Back to searching, for someone whose opponent fell through. */
	private void again(Waiting one) {
		Set<Line> lines;
		synchronized (this) {
			lines = Set.copyOf(one.lines);
			one.lines.clear();
			taken.remove(one);
		}
		if (!lines.isEmpty()) {
			join(new Waiting(one.player, one.mode, one.strength), lines);
		}
	}

	private void tell(Waiting one, Open match) {
		end(one, match.mode() + " " + match.match());
	}

	/** Only has tabs left if something went wrong. They have to ask again. */
	private void dismiss(Waiting one) {
		end(one, null);
	}

	private synchronized void end(Waiting one, String answer) {
		taken.remove(one);
		one.lines.forEach(line -> line.end(answer));
		one.lines.clear();
	}
}
