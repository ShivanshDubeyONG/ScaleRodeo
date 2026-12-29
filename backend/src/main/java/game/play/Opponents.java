package game.play;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

import org.springframework.stereotype.Component;

import game.engine.Balance;
import game.engine.Balance.Arena;
import game.engine.Balance.BotLevel;
import game.engine.Components;
import game.engine.Design;
import game.engine.DesignCheck;
import game.engine.Engine;
import game.engine.Result;
import game.play.Errors.Refused;
import game.play.Matches.Kind;
import game.play.Matches.Open;
import game.play.Matches.Player;
import game.play.Matches.Rival;
import game.play.Matches.Saved;
import game.problem.Cases;
import game.problem.Level;
import game.problem.Levels;
import game.problem.Mode;
import game.search.Bot;
import tools.jackson.databind.json.JsonMapper;

/** Who a player meets, and on which case. {@link Matchmaker} looks for a live player first. */
@Component
class Opponents {

	/** What a guest is called in someone else's match. */
	private static final String NAMELESS = "Guest";

	private final Cases cases;

	private final Components components;

	private final Engine engine;

	private final Bot bot;

	private final Balance balance;

	private final Matches matches;

	private final Attempts attempts;

	private final Levels levels;

	private final JsonMapper json;

	Opponents(Cases cases, Components components, Engine engine, Bot bot, Balance balance, Matches matches, Attempts attempts, Levels levels,
			JsonMapper json) {
		this.cases = cases;
		this.components = components;
		this.engine = engine;
		this.bot = bot;
		this.balance = balance;
		this.matches = matches;
		this.attempts = attempts;
		this.levels = levels;
		this.json = json;
	}

	/** The Solo level this player has to clear before Ranked, or null. */
	Level clearFirst(UUID player) {
		Level needed = levels.all().stream().filter(level -> level.number() == balance.ranked().afterLevel()).findFirst().orElseThrow();
		Attempts.Best best = attempts.best(player).get(needed.id());
		return best != null && best.stars() > 0 ? null : needed;
	}

	void mustBeOpen(UUID player, Mode mode) {
		Level needed = mode == Mode.RANKED ? clearFirst(player) : null;
		if (needed != null) {
			throw new Refused("not_open", "Get a star at Solo Level " + needed.number() + " first. Then Ranked opens.");
		}
	}

	/** This player, as the next match will take them. */
	Player player(UUID guest, Mode mode) {
		String name = matches.name(guest).orElse(NAMELESS);
		return mode == Mode.RANKED ? new Player(guest, name, matches.rating(guest), matches.arena(guest)) : new Player(guest, name, null, null);
	}

	/**
	 * Two real players on one case with one seed. The lower arena decides which, and gives its parts, time and tests.
	 *
	 * @return the match of each, or nothing if one of them is in a match already
	 */
	Optional<List<UUID>> live(Player one, Player other, Mode mode) {
		Arena arena = mode == Mode.RANKED ? Stream.of(one, other).map(Player::arena).min(Comparator.comparingInt(Arena::number)).orElseThrow() : null;
		Level level = next(List.of(one.guest(), other.guest()), mode, arena);
		return matches.startLive(List.of(one, other), mode, level.id(), ThreadLocalRandom.current().nextLong(), arena);
	}

	/**
	 * Against a saved design for the case, or else a bot.
	 *
	 * @param wanted asked again at the end, because a bot takes a moment to build
	 */
	Optional<Open> fallback(UUID guest, Mode mode, BooleanSupplier wanted) {
		long seed = ThreadLocalRandom.current().nextLong();
		Player player = player(guest, mode);
		Level level = next(List.of(guest), mode, player.arena());
		int strength = mode == Mode.RANKED ? player.rating() : matches.skill(guest);
		Rival rival = saved(guest, mode, level, seed, strength).orElseGet(() -> bot(level, seed, strength, player.arena()));
		return wanted.getAsBoolean() ? Optional.of(matches.start(guest, mode, level.id(), seed, player.rating(), player.arena(), rival)) : Optional.empty();
	}

	/**
	 * The first case none of these players has had yet, or else the one from longest ago. So none comes twice in a row, as long
	 * as there are enough.
	 *
	 * @param arena null in Casual
	 */
	private Level next(List<UUID> guests, Mode mode, Arena arena) {
		List<List<String>> played = guests.stream().map(guest -> matches.playedCases(guest, mode)).toList();
		return cases.of(mode)
			.stream()
			.filter(level -> arena == null || level.chapter() == arena.number())
			.min(Comparator.comparingInt(level -> played.stream().mapToInt(theirs -> theirs.indexOf(level.id())).max().orElseThrow()))
			.orElseThrow();
	}

	/** What another player submitted for this case, tested again with the traffic of this match. */
	private Optional<Rival> saved(UUID guest, Mode mode, Level level, long seed, int strength) {
		for (Saved saved : matches.saved(guest, mode, level.id(), strength)) {
			Design design = json.readValue(saved.design(), Design.class);
			// The case may have changed since it was played.
			if (DesignCheck.all(design, withVariant(level).known(), components).isEmpty()) {
				Result result = engine.run(design, level.complete(), seed);
				return Optional.of(new Rival(Kind.SAVED, saved.name() == null ? NAMELESS : saved.name(), saved.rating(), design, result.score().total(),
						result.overall().cost(), null, saved.match()));
			}
		}
		return Optional.empty();
	}

	/** For a design from someone who may have had the variant. */
	Level withVariant(Level level) {
		return level.offering(Stream.concat(level.offered().stream(), Stream.of(balance.crate().gives())).distinct().toList());
	}

	/**
	 * A bot gets what a player gets: the case, the same components and as many picks. It cannot see what the player picks.
	 *
	 * @param strength the player's rating, or hidden skill in Casual
	 * @param arena null in Casual
	 */
	private Rival bot(Level level, long seed, int strength, Arena arena) {
		Balance.Casual rules = balance.casual();
		Random random = new Random(seed);
		String name = rules.names().get(random.nextInt(rules.names().size()));
		int within = balance.ranked().botWithin();
		Integer rating = arena == null ? null : (Integer) Math.max(0, strength + random.nextInt(-within, within + 1));
		BotLevel plays = arena == null ? rules.botFor(strength) : arena.botFor(rating);
		Design design = bot.play(level.startingDesign(), level.known(), arena == null ? 0 : arena.picks(), balance.ranked().free(), seed, plays);
		Result result = engine.run(design, level.complete(), seed);
		return new Rival(Kind.BOT, name, rating, design, result.score().total(), result.overall().cost(), plays.most(), null);
	}
}
