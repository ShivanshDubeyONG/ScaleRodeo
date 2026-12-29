package game.problem;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import game.engine.Balance;
import game.engine.Components;
import game.engine.Design;
import game.engine.Design.Link;
import game.engine.Design.Node;
import game.engine.Engine;
import game.engine.Problem.Kind;
import game.engine.Result;
import tools.jackson.databind.json.JsonMapper;

/** The Casual and Ranked cases. A match picks its own seed, so what is promised here has to hold for many of them. */
class CasesTest {

	private static List<Level> cases;

	private static List<Level> ranked;

	private static List<Level> levels;

	private static Engine engine;

	private static Components components;

	private static Balance balance;

	private static Balance.Ranked rules;

	@BeforeAll
	static void load() throws Exception {
		JsonMapper json = new JsonMapper();
		components = json.readValue(new ClassPathResource("components.json").getContentAsByteArray(), Components.class);
		balance = json.readValue(new ClassPathResource("balance.json").getContentAsByteArray(), Balance.class);
		engine = new Engine(components, balance);
		rules = balance.ranked();
		Cases both = new Cases(json, components);
		cases = both.of(Mode.CASUAL);
		ranked = both.of(Mode.RANKED);
		levels = new Levels(json, components).all();
	}

	@Test
	void thereAreTwoAndNoneIsASoloLevel() {
		assertThat(cases).extracting(Level::id).containsExactly("casual-1", "casual-2");
		assertThat(levels).extracting(Level::id).doesNotContain("casual-1", "casual-2");
		assertThat(levels).extracting(Level::story).doesNotContainAnyElementsOf(cases.stream().map(Level::story).toList());
		assertThat(cases).noneMatch(Level::needsAccount);
	}

	/** The parts of each arena, by section 7 of MVP.md. A higher one keeps the parts of those below it. */
	@Test
	void theRankedCasesAreTheirOwnAndUseOnlyThePartsOfTheirArena() {
		assertThat(ranked).extracting(Level::id).containsExactly("ranked-1", "ranked-2", "ranked-3", "ranked-4", "ranked-5", "ranked-6", "ranked-7", "ranked-8",
				"ranked-9", "ranked-10");
		assertThat(ranked).extracting(Level::chapter).containsExactly(1, 1, 1, 2, 3, 3, 4, 5, 6, 7);
		List<String> parts = new ArrayList<>(List.of("app-server", "database", "load-balancer", "cache", "cdn", "object-storage"));
		assertThat(arena(1)).allSatisfy(level -> assertThat(level.offered()).containsExactlyInAnyOrderElementsOf(parts));
		parts.addAll(List.of("read-replica", "queue", "worker"));
		assertThat(arena(2)).allSatisfy(level -> assertThat(level.offered()).containsExactlyInAnyOrderElementsOf(parts));
		parts.addAll(List.of("rate-limiter", "nosql-database", "api-gateway"));
		assertThat(arena(3)).allSatisfy(level -> assertThat(level.offered()).containsExactlyInAnyOrderElementsOf(parts));
		int number = 3;
		for (List<String> added : List.of(List.of("sharding", "circuit-breaker", "health-check"), List.of("event-stream", "search-index", "autoscaler"),
				List.of("second-region", "global-router", "standby-database"), List.of("id-generator", "geo-index", "stream-processor"))) {
			parts.addAll(added);
			assertThat(arena(++number)).isNotEmpty()
				.allSatisfy(level -> assertThat(parts).containsAll(level.offered()))
				.allSatisfy(level -> assertThat(level.offered()).as("%s has something new", level.id()).containsAnyElementsOf(added));
		}
		assertThat(Stream.concat(levels.stream(), cases.stream())).extracting(Level::story)
			.doesNotContainAnyElementsOf(ranked.stream().map(Level::story).toList());
		assertThat(ranked).allSatisfy(level -> {
			assertThat(level.source().url()).startsWith("https://");
			assertThat(level.simplified()).isNotBlank();
		});
		assertThat(ranked).extracting(level -> level.source().url()).doesNotHaveDuplicates();
	}

	private static List<Level> arena(int number) {
		return ranked.stream().filter(level -> level.chapter() == number).toList();
	}

	/** Arena 2 is about finishing a system, so the front stands and works, and nothing is there for the slow tasks. */
	@Test
	void arenaTwoStartsHalfBuilt() {
		assertThat(arena(2)).isNotEmpty().allSatisfy(level -> {
			assertThat(types(level.startingDesign().nodes())).contains("load-balancer", "app-server", "database").doesNotContain("queue", "worker");
			assertThat(level.referenceDesigns()).allSatisfy(reference -> assertThat(reference.design().nodes()).containsAll(level.startingDesign().nodes()));
		});
	}

	/** From Arena 3 on it is about building a system, with no more parts than a player may pick. */
	@Test
	void fromArenaThreeTheBoardIsEmptyAndThePicksAreEnough() {
		assertThat(ranked.stream().filter(level -> level.chapter() >= 3)).isNotEmpty().allSatisfy(level -> {
			assertThat(level.startingDesign().nodes()).isEmpty();
			assertThat(level.offered()).containsAll(rules.free()).hasSize(rules.free().size() + 10);
			assertThat(level.referenceDesigns()).allSatisfy(reference -> assertThat(
					types(reference.design().nodes()).stream().distinct().filter(type -> !rules.free().contains(type)))
				.hasSizeLessThanOrEqualTo(rules.arena(level.chapter()).picks()));
		});
	}

	/** Otherwise whoever learned one answer could build it every time, without reading the case. */
	@Test
	void noBuildThatFitsTheBudgetsMeetsTheGoalOfEveryCaseInArenaOne() {
		int tried = 0;
		for (int servers = 1; servers <= 7; servers++) {
			for (int caches = 0; caches <= 2; caches++) {
				for (boolean cdn : new boolean[] { false, true }) {
					for (boolean files : new boolean[] { false, true }) {
						Design design = build(servers, caches, cdn, files);
						assertThat(arena(1)).as("%d servers, %d caches, CDN %s, files %s", servers, caches, cdn, files).anyMatch(level -> {
							Result result = engine.run(design, level.complete(), level.seed());
							return result.overall().cost() > level.budget() || !result.overall().goalMet();
						});
						tried++;
					}
				}
			}
		}
		assertThat(tried).isEqualTo(84);
	}

	/** Everything connected the way it helps most. */
	private static Design build(int servers, int caches, boolean cdn, boolean files) {
		List<Node> nodes = new ArrayList<>(List.of(new Node("load-balancer-1", "load-balancer"), new Node("database-1", "database")));
		List<Link> links = new ArrayList<>();
		links.add(new Link("users", cdn ? "cdn-1" : "load-balancer-1"));
		if (cdn) {
			nodes.add(new Node("cdn-1", "cdn"));
			links.add(new Link("cdn-1", "load-balancer-1"));
		}
		if (files) {
			nodes.add(new Node("object-storage-1", "object-storage"));
		}
		for (int cache = 1; cache <= caches; cache++) {
			nodes.add(new Node("cache-" + cache, "cache"));
		}
		for (int server = 1; server <= servers; server++) {
			String id = "app-server-" + server;
			nodes.add(new Node(id, "app-server"));
			links.add(new Link("load-balancer-1", id));
			links.add(new Link(id, "database-1"));
			if (files) {
				links.add(new Link(id, "object-storage-1"));
			}
			for (int cache = 1; cache <= caches; cache++) {
				links.add(new Link(id, "cache-" + cache));
			}
		}
		return new Design(nodes, links);
	}

	/** Big Cache is worth its price only where Basic Cache is too small. */
	@Test
	void eachCacheIsTheBetterOneInOneCaseOfArenaThree() {
		Level logs = arena(3).getLast();
		int room = components.find("cache").holds();
		assertThat(logs.popular().get(Kind.READ).items()).isGreaterThan(room).isLessThan(components.find("big-cache").holds());
		Level words = arena(3).getFirst();
		assertThat(words.popular().get(Kind.READ).items()).isLessThan(room);
		Design script = words.referenceDesigns().get(1).design();
		for (long seed = 0; seed < 50; seed++) {
			assertThat(score(logs, cached(3, "big-cache"), seed)).as("seed %d", seed).isGreaterThan(score(logs, cached(3, "cache"), seed) + 10);
			assertThat(score(words, script, seed)).as("seed %d", seed).isGreaterThan(score(words, swapped(script), seed) + 10);
		}
	}

	/** Items add options, not power: whoever has no Big Cache can score as much for the same money. */
	@Test
	void nobodyNeedsBigCacheForTheBestScore() {
		Level logs = arena(3).getLast();
		Design without = logs.referenceDesigns().getFirst().design();
		assertThat(without.nodes()).extracting(Node::type).doesNotContain("cache", "big-cache");
		for (long seed = 0; seed < 50; seed++) {
			Result with = engine.run(cached(3, "big-cache"), logs.complete(), seed);
			Result other = engine.run(without, logs.complete(), seed);
			assertThat(other.score().total()).isCloseTo(with.score().total(), within(balance.casual().tieWithin()));
			assertThat(other.overall().cost()).isEqualTo(with.overall().cost());
		}
	}

	private static int score(Level level, Design design, long seed) {
		return engine.run(design, level.complete(), seed).score().total();
	}

	private static Design cached(int servers, String cache) {
		Design design = build(servers, 1, false, false);
		return cache.equals("cache") ? design : swapped(design);
	}

	/** With Big Cache where Basic Cache was. */
	private static Design swapped(Design design) {
		return new Design(design.nodes().stream().map(node -> node.type().equals("cache") ? new Node(node.id(), "big-cache") : node).toList(), design.links());
	}

	@Test
	void theyAskForDifferentThings() {
		Level first = cases.getFirst();
		Level second = cases.getLast();
		assertThat(first.goal()).isNotEqualTo(second.goal());
		assertThat(first.delayLimitMs()).isLessThan(second.delayLimitMs());
		assertThat(first.maxWaitSeconds()).isZero();
		assertThat(second.maxWaitSeconds()).isPositive();
	}

	@Test
	void twoDifferentDesignsScoreWellWithAnySeed() {
		for (Level level : all()) {
			assertThat(level.referenceDesigns()).hasSizeGreaterThanOrEqualTo(2);
			assertThat(level.referenceDesigns()).extracting(reference -> types(reference.design().nodes())).doesNotHaveDuplicates();
			for (Level.Reference reference : level.referenceDesigns()) {
				for (long seed = 0; seed < 50; seed++) {
					Result result = engine.run(reference.design(), level.complete(), seed);
					assertThat(result.score().total()).as("%s: %s, seed %d", level.id(), reference.name(), seed).isGreaterThanOrEqualTo(85);
				}
			}
		}
	}

	@Test
	void theirScoresAreTheOnesInThePlan() {
		assertThat(all().stream()
			.map(level -> Stream.concat(Stream.of(level.startingDesign()), level.referenceDesigns().stream().map(Level.Reference::design))
				.filter(design -> !design.nodes().isEmpty()) // an empty board cannot run
				.map(design -> engine.run(design, level.complete(), level.seed()).score().total())
				.toList())).containsExactly(List.of(0, 90, 87), List.of(7, 96, 93), List.of(3, 99, 97),
						List.of(4, 95, 92), List.of(2, 94, 91), List.of(0, 96, 97), List.of(98, 99), List.of(96, 88), List.of(91, 86),
						List.of(94, 88), List.of(92, 92), List.of(92, 94));
	}

	@Test
	void theHiddenPartsMakeADifference() {
		for (Level level : all()) {
			assertThat(level.hiddenFlows()).isNotEmpty();
			assertThat(level.failures()).isNotEmpty();
			assertThat(level.complete()).isNotEqualTo(level.known());
		}
	}

	private static List<Level> all() {
		return Stream.concat(cases.stream(), ranked.stream()).toList();
	}

	private static List<String> types(List<Node> nodes) {
		return nodes.stream().map(Node::type).sorted().toList();
	}
}
