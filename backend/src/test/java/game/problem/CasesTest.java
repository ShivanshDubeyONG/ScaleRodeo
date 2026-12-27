package game.problem;

import static org.assertj.core.api.Assertions.assertThat;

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
import game.engine.Result;
import tools.jackson.databind.json.JsonMapper;

/** The Casual and Ranked cases. A match picks its own seed, so what is promised here has to hold for many of them. */
class CasesTest {

	private static List<Level> cases;

	private static List<Level> ranked;

	private static List<Level> levels;

	private static Engine engine;

	@BeforeAll
	static void load() throws Exception {
		JsonMapper json = new JsonMapper();
		Components components = json.readValue(new ClassPathResource("components.json").getContentAsByteArray(), Components.class);
		Balance balance = json.readValue(new ClassPathResource("balance.json").getContentAsByteArray(), Balance.class);
		engine = new Engine(components, balance);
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

	/** Arena 1 has these six parts, by section 7 of MVP.md. */
	@Test
	void theRankedCasesAreTheirOwnAndUseOnlyThePartsOfArenaOne() {
		assertThat(ranked).extracting(Level::id).containsExactly("ranked-1", "ranked-2", "ranked-3");
		assertThat(Stream.concat(levels.stream(), cases.stream())).extracting(Level::story)
			.doesNotContainAnyElementsOf(ranked.stream().map(Level::story).toList());
		assertThat(ranked).allSatisfy(level -> {
			assertThat(level.offered()).containsExactlyInAnyOrder("app-server", "database", "load-balancer", "cache", "cdn", "object-storage");
			assertThat(level.source().url()).startsWith("https://");
			assertThat(level.simplified()).isNotBlank();
		});
		assertThat(ranked).extracting(level -> level.source().url()).doesNotHaveDuplicates();
	}

	/** Otherwise whoever learned one answer could build it every time, without reading the case. */
	@Test
	void noBuildThatFitsTheBudgetsMeetsTheGoalOfEveryRankedCase() {
		int tried = 0;
		for (int servers = 1; servers <= 7; servers++) {
			for (int caches = 0; caches <= 2; caches++) {
				for (boolean cdn : new boolean[] { false, true }) {
					for (boolean files : new boolean[] { false, true }) {
						Design design = build(servers, caches, cdn, files);
						assertThat(ranked).as("%d servers, %d caches, CDN %s, files %s", servers, caches, cdn, files).anyMatch(level -> {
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
				.map(design -> engine.run(design, level.complete(), level.seed()).score().total())
				.toList())).containsExactly(List.of(0, 90, 87), List.of(7, 96, 93), List.of(3, 99, 97),
						List.of(4, 95, 92), List.of(2, 94, 91));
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
