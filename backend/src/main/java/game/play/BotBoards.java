package game.play;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import game.engine.Balance;
import game.engine.Balance.BotLevel;
import game.engine.Components;
import game.engine.Design;
import game.engine.DesignCheck;
import game.problem.Level;
import game.search.Bot;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * What a bot submits. Finding a good board takes many runs, which a small server needs minutes for, so the bots have built theirs already: a few for
 * each case and strength, in {@code bots/<case>.json}. BotBoardsTest writes those files, and fails once the bots would build something else.
 */
@Component
class BotBoards {

	/** @param seed what the bot began with */
	record Prepared(long seed, Design design) {
	}

	private final Bot bot;

	private final Balance balance;

	private final Components components;

	private final JsonMapper json;

	BotBoards(Bot bot, Balance balance, Components components, JsonMapper json) {
		this.bot = bot;
		this.balance = balance;
		this.components = components;
		this.json = json;
	}

	/**
	 * One of those, or a new one for a case that has none or has changed since.
	 *
	 * @param picks how many components a player picks, 0 if this case comes with its parts
	 */
	Design any(Level level, BotLevel plays, int picks, long seed) {
		List<Design> fitting = prepared(level).getOrDefault(plays.from(), List.of())
			.stream()
			.map(Prepared::design)
			.filter(design -> DesignCheck.all(design, level.known(), components).isEmpty())
			.toList();
		return fitting.isEmpty() ? build(level, plays, picks, seed) : fitting.get(new Random(seed).nextInt(fitting.size()));
	}

	Design build(Level level, BotLevel plays, int picks, long seed) {
		return bot.play(level.startingDesign(), level.known(), picks, balance.ranked().free(), seed, plays);
	}

	/** By the points that a strength starts from. Read again each time, because that is quick and most cases are not played at once. */
	Map<Integer, List<Prepared>> prepared(Level level) {
		ClassPathResource file = new ClassPathResource("bots/" + level.id() + ".json");
		if (!file.exists()) {
			return Map.of();
		}
		try {
			return json.readValue(file.getContentAsByteArray(), new TypeReference<>() {
			});
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}
}
