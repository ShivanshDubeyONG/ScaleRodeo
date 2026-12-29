package game.problem;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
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
import game.engine.DesignCheck;
import game.engine.Engine;
import game.engine.Problem;
import game.engine.Result;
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
	void chaptersHaveFiveLevelsEachAndOnlyTheFirstIsOpenToGuests() {
		assertThat(levels.all()).extracting(Level::id)
			.containsExactlyElementsOf(IntStream.rangeClosed(1, 25).mapToObj(number -> "solo-" + number).toList());
		for (Level level : levels.all()) {
			assertThat(level.chapter()).as(level.id()).isEqualTo((level.number() + 4) / 5);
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
			.containsExactly(4, 7, 2, 2, 0, 1, 46, 26, 33, 15, 0, 0, 18, 45, 46, 30, 4, 44, 37, 1, 10, 0, 47, 24);
		assertThat(levels.all()).extracting(LevelsTest::references)
			.containsExactly(List.of(100), List.of(87, 91), List.of(88, 93), List.of(88, 93, 86), List.of(91, 87),
					List.of(95, 93), List.of(90, 89), List.of(100, 94), List.of(98, 94), List.of(100, 91),
					List.of(89, 96), List.of(100, 89), List.of(94, 97), List.of(91, 92), List.of(93, 93),
					List.of(91, 92), List.of(99, 96), List.of(91, 95), List.of(91, 90), List.of(92, 97),
					List.of(96, 94), List.of(97, 92), List.of(97, 93), List.of(91, 96), List.of(98, 86));
	}

	/** A level that can be won without what it teaches does not teach it. */
	@Test
	void theComponentALevelTeachesIsMissingAtFirstAndInEveryGoodDesign() {
		Map<String, String> taught = new HashMap<>(Map.of("solo-6", "queue", "solo-7", "rate-limiter", "solo-8", "event-stream", "solo-9",
				"waiting-room", "solo-10", "fair-queue", "solo-11", "lease-cache", "solo-13", "sharding", "solo-15",
				"checked-switch"));
		taught.putAll(Map.of("solo-14", "id-generator", "solo-16", "jitter-backoff", "solo-18", "load-shedder", "solo-23", "geo-index", "solo-25", "global-router"));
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

	/** Parts that exist for one lesson stay in that lesson. */
	@Test
	void partsForOneLessonAreOnlyLentWhereTheyAreTaught() {
		Map<String, List<String>> lent = new HashMap<>(Map.of("lease-cache", List.of("solo-11"), "data-service", List.of("solo-12"), "sharding",
				List.of("solo-12", "solo-13", "solo-14", "solo-23"), "id-generator", List.of("solo-14"), "early-switch", List.of("solo-15"), "checked-switch", List.of("solo-15")));
		lent.putAll(Map.of("backoff", List.of("solo-16"), "key-store", List.of("solo-17"), "load-shedder", List.of("solo-18"), "confirmed-standby", List.of("solo-19"),
				"settings-copy", List.of("solo-20"), "cpu-autoscaler", List.of("solo-21"), "mixed-feed-builder", List.of("solo-22"), "geo-index", List.of("solo-23"),
				"scheduled-scaler", List.of("solo-24"), "cold-region", List.of("solo-25")));
		lent.forEach((type, ids) -> assertThat(levels.all()).as(type)
			.filteredOn(level -> level.offered().contains(type))
			.extracting(Level::id)
			.containsExactlyElementsOf(ids));
	}

	@Test
	void aStampedeIsNotSolvedByPayingForMoreOfTheSame() {
		Level level = levels.find("solo-11").orElseThrow();
		assertThat(score(level, board(3, "cache", 1, null, 1, 3))).isLessThan(80);
		assertThat(score(level, board(5, "cache", 2, null, 1, 0))).isLessThan(50);
		assertThat(databaseQueries(level, level.startingDesign(), 6)).isGreaterThan(10_000);
		assertThat(databaseQueries(level, level.referenceDesigns().getFirst().design(), 6)).isLessThan(2_500);
	}

	/** The same traffic with nobody busier than the rest is no problem at all, so the uneven load is the whole problem. */
	@Test
	void aBusyChannelIsTheOnlyThingWrongInLevelTwelve() {
		Level level = levels.find("solo-12").orElseThrow();
		Problem uneven = level.complete();
		Problem even = new Problem(uneven.seconds(), uneven.flows(), uneven.trafficVariation(), Map.of(), uneven.queriesPerRead(),
				uneven.queriesPerWrite(), uneven.distanceMs(), uneven.maxLagSeconds(), 0, 0, uneven.failures(),
				uneven.delayLimitMs(), uneven.target(), uneven.budget(), uneven.goodCost(), uneven.offered(), uneven.limits(), null, false);
		assertThat(engine.run(level.startingDesign(), even, level.seed()).score().total()).isGreaterThanOrEqualTo(95);
		assertThat(level.flows()).as("traffic is steady").allMatch(flow -> flow.from() == 0 && flow.to() == level.seconds());
		assertThat(level.hiddenFlows()).isEmpty();

		assertThat(score(level, board(3, null, 0, "sharding", 4, 0))).as("another shard").isLessThan(10);
		Design quietCopies = board(3, null, 0, "sharding", 3, 0);
		quietCopies = with(quietCopies, "read-replica", 1, "sharding-1", "database-2");
		quietCopies = with(quietCopies, "read-replica", 2, "sharding-1", "database-2");
		assertThat(DesignCheck.all(quietCopies, uneven, components)).isEmpty();
		assertThat(score(level, quietCopies)).as("the same two copies, but of an idle database").isLessThan(10);

		List<Double> before = loads(level, level.startingDesign());
		List<Double> after = loads(level, level.referenceDesigns().getFirst().design());
		assertThat(before.getFirst()).isGreaterThan(1.5);
		assertThat(before.get(1)).isLessThan(0.7);
		assertThat(after).allMatch(load -> load < 0.9);
	}

	@Test
	void writesNeedMoreDatabasesAndMoreDatabasesNeedSharding() {
		Level level = levels.find("solo-13").orElseThrow();
		assertThat(score(level, board(3, null, 0, null, 1, 2))).as("replicas").isLessThan(20);
		assertThat(score(level, board(3, "cache", 1, null, 1, 0))).as("a cache").isLessThan(30);
		assertThat(score(level, board(3, null, 0, null, 3, 0))).as("three databases and no sharding").isLessThan(70);
		assertThat(score(level, board(3, null, 0, "sharding", 3, 0))).isGreaterThanOrEqualTo(85);
	}

	/** Same boards, same traffic: without the need for unique ids nothing would be wrong at the start. */
	@Test
	void takenNumbersAreWhatIsWrongInLevelFourteen() {
		Level level = levels.find("solo-14").orElseThrow();
		Problem asked = level.known();
		Problem careless = new Problem(asked.seconds(), asked.flows(), asked.trafficVariation(), Map.of(), asked.queriesPerRead(),
				asked.queriesPerWrite(), 0, 0, 0, 0, List.of(), asked.delayLimitMs(), asked.target(), asked.budget(), asked.goodCost(),
				asked.offered(), asked.limits(), null, false);
		assertThat(engine.run(level.startingDesign(), careless, level.seed()).score().total()).isGreaterThanOrEqualTo(95);
		assertThat(engine.run(level.startingDesign(), asked, level.seed()).score().total()).isLessThan(50);

		Result start = engine.run(level.startingDesign(), level.complete(), level.seed());
		assertThat(taken(start, 0)).isGreaterThan(190);
		assertThat(start.timeline()).allMatch(second -> taken(start, second.second()) > 100);
		for (Level.Reference reference : level.referenceDesigns()) {
			Result result = engine.run(reference.design(), level.complete(), level.seed());
			assertThat(result.timeline()).as(reference.name()).allMatch(second -> taken(result, second.second()) == 0);
			assertThat(written(result)).as(reference.name()).isGreaterThan(1.5 * written(start));
		}
	}

	/** One database counts right, but cannot keep up. More of anything else keeps handing out the same numbers. */
	@Test
	void levelFourteenCannotBeWonByLettingWritesGo() {
		Level level = levels.find("solo-14").orElseThrow();
		Design one = new Design(List.of(new Node("app-server-1", "app-server"), new Node("database-1", "database")),
				List.of(new Link("users", "app-server-1"), new Link("app-server-1", "database-1")));
		assertThat(DesignCheck.all(one, level.complete(), components)).isEmpty();
		assertThat(score(level, one)).as("one database").isLessThan(30);
		assertThat(score(level, board(2, null, 0, "sharding", 3, 0))).as("a third database").isLessThan(50);
		assertThat(score(level, board(2, "cache", 1, "sharding", 2, 0))).as("a cache").isLessThan(50);
	}

	private static double taken(Result result, int second) {
		return result.timeline().get(second).components().stream()
			.filter(component -> component.ids() != null)
			.mapToDouble(component -> component.ids().taken())
			.sum();
	}

	private static double written(Result result) {
		return result.timeline().stream().mapToDouble(Result.Second::good).sum();
	}

	@Test
	void switchingTooSoonLosesRecordsAndNotMovingIsNoWayOut() {
		Level level = levels.find("solo-15").orElseThrow();
		Result early = engine.run(level.startingDesign(), level.complete(), level.seed());
		Result patient = engine.run(level.referenceDesigns().getFirst().design(), level.complete(), level.seed());
		assertThat(early.timeline().get(30).old()).isGreaterThan(300);
		assertThat(early.timeline().stream().mapToDouble(Result.Second::old).sum()).isGreaterThan(35_000);
		assertThat(patient.timeline()).allMatch(second -> second.old() == 0);
		assertThat(score(level, board(4, "cache", 1, "checked-switch", 2, 0))).as("two old databases and a cache").isLessThan(80);
	}

	private static double databaseQueries(Level level, Design design, int second) {
		return engine.run(design, level.complete(), level.seed()).timeline().get(second).components().stream()
			.filter(component -> component.type().equals("database"))
			.mapToDouble(Result.ComponentSecond::received)
			.sum();
	}

	private static List<Double> loads(Level level, Design design) {
		return engine.run(design, level.complete(), level.seed()).timeline().get(20).components().stream()
			.filter(component -> component.type().equals("database"))
			.sorted(java.util.Comparator.comparing(Result.ComponentSecond::id))
			.map(Result.ComponentSecond::load)
			.toList();
	}

	/** A load balancer, servers, and everything else connected to everything that may use it. */
	private static Design board(int servers, String cache, int caches, String sharder, int databases, int replicas) {
		Design design = new Design(List.of(new Node("load-balancer-1", "load-balancer")),
				List.of(new Link("users", "load-balancer-1")));
		String[] apps = IntStream.rangeClosed(1, servers).mapToObj(i -> "app-server-" + i).toArray(String[]::new);
		for (int i = 1; i <= servers; i++) {
			design = with(design, "app-server", i, "load-balancer-1");
		}
		for (int i = 1; i <= caches; i++) {
			design = with(design, cache, i, apps);
		}
		if (sharder != null) {
			design = with(design, sharder, 1, apps);
		}
		String[] askers = sharder == null ? apps : new String[] { sharder + "-1" };
		for (int i = 1; i <= databases; i++) {
			design = with(design, "database", i, askers);
		}
		for (int i = 1; i <= replicas; i++) {
			design = with(with(design, "read-replica", i, askers), null, 0, "database-1");
		}
		return design;
	}

	/** Adds a component, or with no type connects the last one to more. */
	private static Design with(Design design, String type, int number, String... from) {
		List<Node> nodes = new ArrayList<>(design.nodes());
		if (type != null) {
			nodes.add(new Node(type + "-" + number, type));
		}
		List<Link> links = new ArrayList<>(design.links());
		for (String each : from) {
			links.add(new Link(each, nodes.getLast().id()));
		}
		return new Design(nodes, links);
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
