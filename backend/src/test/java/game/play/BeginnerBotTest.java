package game.play;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.LongStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import game.engine.Balance;
import game.engine.Balance.BotLevel;
import game.engine.Components;
import game.engine.Design;
import game.engine.Design.Link;
import game.engine.Design.Node;
import game.engine.Engine;
import game.engine.Result;
import game.play.Verdict.Outcome;
import game.problem.Cases;
import game.problem.Level;
import game.problem.Mode;
import game.search.Bot;
import tools.jackson.databind.json.JsonMapper;

/** The first opponent anyone meets. Doing nothing must not beat it, and doing a little must be enough to. */
class BeginnerBotTest {

	private static final int SEEDS = 60;

	private static Design with(Design start, List<Node> nodes, List<Link> links) {
		return new Design(Stream.concat(start.nodes().stream(), nodes.stream()).toList(),
				Stream.concat(start.links().stream(), links.stream()).toList());
	}

	/** One or two parts more than the starting board: a CDN, or a cache and one more of what does the work. In Ranked, the first reference design. */
	private static Design improved(Level level) {
		if (level.id().startsWith("ranked-")) {
			return level.referenceDesigns().getFirst().design();
		}
		Node cache = new Node("cache-1", "cache");
		Link used = new Link("app-server-1", "cache-1");
		return level.id().equals("casual-1")
				? with(level.startingDesign(), List.of(cache, new Node("app-server-2", "app-server")),
						List.of(used, new Link("load-balancer-1", "app-server-2"), new Link("app-server-2", "cache-1"),
								new Link("app-server-2", "database-1")))
				: with(level.startingDesign(), List.of(cache, new Node("worker-2", "worker")),
						List.of(used, new Link("queue-1", "worker-2")));
	}

	/** Whoever reaches a higher arena is no beginner. */
	private static boolean isForBeginners(Level level) {
		return !level.id().startsWith("ranked-") || level.chapter() == 1;
	}

	@Test
	void doingNothingHardlyEverWinsAndASmallImprovementUsuallyDoes() throws Exception {
		JsonMapper json = new JsonMapper();
		Components components = json.readValue(new ClassPathResource("components.json").getContentAsByteArray(), Components.class);
		Balance balance = json.readValue(new ClassPathResource("balance.json").getContentAsByteArray(), Balance.class);
		Balance.Casual rules = balance.casual();
		Engine engine = new Engine(components, balance);
		Bot bot = new Bot(engine, components, balance);
		Cases cases = new Cases(json, components);
		for (Level level : Stream.of(Mode.values()).flatMap(mode -> cases.of(mode).stream()).filter(BeginnerBotTest::isForBeginners).toList()) {
			BotLevel first = level.id().startsWith("ranked-") ? balance.ranked().arena(1).botFor(balance.ranked().startRating())
					: rules.botFor(rules.startSkill());
			List<Outcome[]> outcomes = LongStream.range(0, SEEDS).map(number -> number * 7919 + 13).mapToObj(seed -> {
				Design theirs = bot.build(level.startingDesign(), level.known(), seed, first);
				Result against = engine.run(theirs, level.complete(), seed);
				return Stream.of(level.startingDesign(), improved(level)).map(design -> {
					Result own = engine.run(design, level.complete(), seed);
					return Verdict.of(own.score().total(), own.overall().cost(), against.score().total(), against.overall().cost(),
							rules.tieWithin()).outcome();
				}).toArray(Outcome[]::new);
			}).toList();
			long untouched = outcomes.stream().filter(each -> each[0] == Outcome.WIN).count();
			long draws = outcomes.stream().filter(each -> each[0] == Outcome.DRAW).count();
			long improved = outcomes.stream().filter(each -> each[1] == Outcome.WIN).count();
			System.out.printf("%s: of %d matches the untouched board wins %d and draws %d, a small improvement wins %d%n", level.id(),
					SEEDS, untouched, draws, improved);
			assertThat(untouched).as(level.id()).isLessThanOrEqualTo(1);
			assertThat(improved).as(level.id()).isGreaterThan(SEEDS / 2);
		}
	}
}
