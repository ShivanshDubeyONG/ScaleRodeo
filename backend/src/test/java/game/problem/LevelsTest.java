package game.problem;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import game.engine.Balance;
import game.engine.Components;
import game.engine.Design;
import game.engine.Design.Link;
import game.engine.Design.Node;
import game.engine.Engine;
import game.engine.Role;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** Runs every problem file against the real engine and the real balance numbers. */
class LevelsTest {

	private static Components components;

	private static Levels levels;

	private static Engine engine;

	@BeforeAll
	static void load() throws IOException {
		JsonMapper json = JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
		components = json.readValue(new ClassPathResource("components.json").getContentAsByteArray(),
				Components.class);
		Balance balance = json.readValue(new ClassPathResource("balance.json").getContentAsByteArray(), Balance.class);
		levels = new Levels(json, components);
		engine = new Engine(components, balance);
	}

	@Test
	void bothChaptersAreCompleteAndOnlyTheFirstIsOpenToGuests() {
		assertThat(levels.all()).extracting(Level::id)
			.containsExactlyElementsOf(IntStream.rangeClosed(1, 10).mapToObj(number -> "solo-" + number).toList());
		for (Level level : levels.all()) {
			assertThat(level.chapter()).as(level.id()).isEqualTo(level.number() <= 5 ? 1 : 2);
			assertThat(level.needsAccount()).as(level.id()).isEqualTo(level.number() > 5);
		}
	}

	@Test
	void everyLevelHasTwoDifferentDesignsThatScoreWell() {
		for (Level level : levels.all()) {
			// PLAN.md section 10: with only a server and a database, Level 1 has one sensible design.
			int least = level.id().equals("solo-1") ? 1 : 2;
			List<List<String>> parts = level.referenceDesigns()
				.stream()
				.map(reference -> reference.design().nodes().stream().map(node -> node.type()).sorted().toList())
				.toList();
			assertThat(parts).as(level.id()).hasSizeGreaterThanOrEqualTo(least).doesNotHaveDuplicates();
		}
	}

	@Test
	void levelTwoStillScoresTheSame() {
		Level level = levels.find("solo-2").orElseThrow();
		assertThat(score(level, level.startingDesign())).isEqualTo(4);
		assertThat(references(level)).containsExactly(87, 91);
	}

	/** Saved results are only worth something while these stay the same. */
	@Test
	void theScoresOfEveryLevelAreFixed() {
		assertThat(levels.all()).filteredOn(level -> !level.startingDesign().nodes().isEmpty())
			.extracting(level -> score(level, level.startingDesign()))
			.containsExactly(4, 7, 2, 2, 0, 1, 46, 26, 33);
		assertThat(levels.all()).extracting(LevelsTest::references)
			.containsExactly(List.of(100), List.of(87, 91), List.of(88, 93), List.of(88, 93, 86), List.of(91, 87),
					List.of(95, 93), List.of(90, 89), List.of(100, 94), List.of(98, 94), List.of(100, 91));
	}

	/** A level that can be won without what it teaches does not teach it. */
	@Test
	void chapterTwoCannotBeWonWithoutTheComponentItTeaches() {
		Map<String, String> taught = Map.of("solo-6", "queue", "solo-7", "rate-limiter", "solo-8", "event-stream", "solo-9",
				"waiting-room", "solo-10", "fair-queue");
		taught.forEach((id, type) -> {
			Level level = levels.find(id).orElseThrow();
			assertThat(level.startingDesign().nodes()).as(id).noneMatch(node -> node.type().equals(type));
			for (Level.Reference reference : level.referenceDesigns()) {
				assertThat(reference.design().nodes()).as(id).anyMatch(node -> node.type().equals(type));
			}
		});
	}

	/** They are two ways to run a checkout queue, not parts to build anything else with. */
	@Test
	void checkoutQueuesStayInTheLevelsAboutCheckout() {
		for (Level level : levels.all()) {
			List<String> queues = level.offered().stream().filter(type -> components.find(type).role() == Role.ROOM).toList();
			assertThat(queues).as(level.id())
				.isEqualTo(level.id().equals("solo-9") ? List.of("waiting-room")
						: level.id().equals("solo-10") ? List.of("waiting-room", "fair-queue") : List.of());
		}
	}

	@Test
	void moreServersDoNotSaveCheckoutAndNeitherDoTooManyRooms() {
		Level level = levels.find("solo-9").orElseThrow();
		assertThat(score(level, checkout(5, 0))).isLessThan(30);
		assertThat(score(level, checkout(1, 2))).isGreaterThanOrEqualTo(85);
		assertThat(score(level, checkout(1, 3))).isLessThan(30);
	}

	private static Design checkout(int servers, int rooms) {
		List<Node> nodes = new ArrayList<>(List.of(new Node("lb", "load-balancer"), new Node("db", "database")));
		List<Link> links = new ArrayList<>(List.of(new Link("users", "lb")));
		for (int room = 1; room <= rooms; room++) {
			nodes.add(new Node("room" + room, "waiting-room"));
			links.add(new Link("lb", "room" + room));
		}
		for (int server = 1; server <= servers; server++) {
			nodes.add(new Node("app" + server, "app-server"));
			links.add(new Link("app" + server, "db"));
			for (int room = 1; room <= rooms; room++) {
				links.add(new Link("room" + room, "app" + server));
			}
			if (rooms == 0) {
				links.add(new Link("lb", "app" + server));
			}
		}
		return new Design(nodes, links);
	}

	private static int score(Level level, Design design) {
		return engine.run(design, level.complete(), level.seed()).score().total();
	}

	private static List<Integer> references(Level level) {
		return level.referenceDesigns().stream().map(reference -> score(level, reference.design())).toList();
	}

	@Test
	void onlyLevelOneStartsEmpty() {
		assertThat(levels.all()).filteredOn(level -> level.startingDesign().nodes().isEmpty())
			.extracting(Level::id)
			.containsExactly("solo-1");
	}

	@Test
	void everyReferenceDesignScores85OrMore() {
		assertThat(levels.all()).isNotEmpty();
		for (Level level : levels.all()) {
			for (Level.Reference reference : level.referenceDesigns()) {
				assertThat(engine.run(reference.design(), level.complete(), level.seed()).score().total())
					.as(level.id() + ", " + reference.name())
					.isGreaterThanOrEqualTo(85);
			}
		}
	}

	@Test
	void everyStartingDesignScoresUnder50() {
		for (Level level : levels.all()) {
			if (!level.startingDesign().nodes().isEmpty()) {
				assertThat(engine.run(level.startingDesign(), level.complete(), level.seed()).score().total())
					.as(level.id())
					.isLessThan(50);
			}
		}
	}

	@Test
	void theKnownProblemLeavesOutTheHiddenParts() {
		Level level = levels.find("solo-2").orElseThrow();
		assertThat(level.known().failures()).isEmpty();
		assertThat(level.known().flows()).hasSize(level.complete().flows().size() - level.hiddenFlows().size());
	}
}
