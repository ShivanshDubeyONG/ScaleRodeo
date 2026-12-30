package game.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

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
import game.problem.Level;
import game.problem.Levels;
import game.search.Change.Kind;
import game.search.Review.Grade;
import game.search.Review.Mark;
import game.search.Review.Reason;
import game.search.Review.Step;
import tools.jackson.databind.json.JsonMapper;

/** Reviews real levels with the real engine and balance numbers. */
class ReviewerTest {

	private static Components components;

	private static Balance balance;

	private static Levels levels;

	private static Engine engine;

	private static Reviewer reviewer;

	@BeforeAll
	static void load() throws IOException {
		JsonMapper json = JsonMapper.builder().build();
		components = json.readValue(new ClassPathResource("components.json").getContentAsByteArray(), Components.class);
		balance = json.readValue(new ClassPathResource("balance.json").getContentAsByteArray(), Balance.class);
		levels = new Levels(json, components);
		engine = new Engine(components, balance);
		reviewer = new Reviewer(engine, components, balance);
	}

	@Test
	void everySuggestionIsLegalAndGivesThePromisedScore() {
		for (Level level : levels.all()) {
			for (Design design : designs(level)) {
				Review review = review(level, design);
				if (review.best() == null) {
					assertThat(review.stronger()).isNull();
					continue;
				}
				List<Step> steps = review.stronger().steps();
				assertThat(steps).hasSizeBetween(1, balance.review().steps()).first().isEqualTo(review.best());
				int score = score(level, design);
				for (Step step : steps) {
					assertThat(step.before()).isEqualTo(score);
					assertThat(step.after()).isGreaterThan(score);
					assertThat(DesignCheck.all(step.change().design(), level.complete(), components)).isEmpty();
					score = score(level, step.change().design());
					assertThat(step.after()).isEqualTo(score);
				}
				assertThat(review.stronger().score()).isEqualTo(score);
				assertThat(review.stronger().design()).isEqualTo(steps.getLast().change().design());
				assertThat(review.stronger().cost()).isLessThanOrEqualTo(level.budget());
			}
		}
	}

	@Test
	void aCacheIsTheBestChangeForRepeatedReads() {
		Level level = level("solo-3");
		Review review = review(level, level.startingDesign());
		assertThat(review.best().change().kind()).isEqualTo(Kind.ADD);
		assertThat(review.best().change().node()).isEqualTo("cache-1");
		assertThat(review.stronger().steps()).extracting(step -> step.change().node()).containsExactly("cache-1", "cache-2");
	}

	/** The review of a weak start should lead to what the level teaches. Level 6 is below: it needs two components. */
	@Test
	void theComponentALevelTeachesIsOnTheWayToAStrongerDesign() {
		for (String[] taught : new String[][] { { "solo-7", "rate-limiter" }, { "solo-8", "event-stream" },
				{ "solo-9", "waiting-room" }, { "solo-10", "fair-queue" },
				{ "solo-11", "lease-cache" }, { "solo-12", "data-service" }, { "solo-13", "sharding" },
				{ "solo-14", "id-generator" }, { "solo-15", "checked-switch" } }) {
			Level level = level(taught[0]);
			Review review = review(level, level.startingDesign());
			assertThat(review.stronger()).as(taught[0]).isNotNull();
			assertThat(review.stronger().design().nodes()).as(taught[0]).anyMatch(node -> node.type().equals(taught[1]));
		}
	}

	@Test
	void troubleWithRecordsIsNamedForWhatItIs() {
		assertThat(bottleneck("solo-12").components()).containsExactly("database-1");
		assertThat(bottleneck("solo-15").reason()).isEqualTo(Reason.MISSING);
		assertThat(bottleneck("solo-15").components()).containsExactly("database-3", "database-4");
		assertThat(bottleneck("solo-14").reason()).isEqualTo(Reason.TAKEN);
		assertThat(bottleneck("solo-14").components()).containsExactly("database-1", "database-2");
		// The first suggestion in Level 13 adds a database, and then records can be in either one.
		Level level = level("solo-13");
		Design two = review(level, level.startingDesign()).best().change().design();
		assertThat(two.nodes()).filteredOn(node -> node.type().equals("database")).hasSize(2);
		Design roomy = review(level, two).best().change().design();
		assertThat(review(level, roomy).bottleneck().reason()).isEqualTo(Reason.ASTRAY);
		assertThat(review(level, roomy).best().change().node()).isEqualTo("sharding-1");
	}

	/** A copy of one shard is a different choice from a copy of all of them. */
	@Test
	void aReplicaCanBeTriedBehindOneShard() {
		Level level = level("solo-12");
		assertThat(new Moves(components, level.complete()).from(level.startingDesign()))
			.anyMatch(change -> change.kind() == Kind.ADD && change.connected()
				.equals(List.of(new Link("database-1", "read-replica-1"), new Link("sharding-1", "read-replica-1"))));
	}

	private static Review.Bottleneck bottleneck(String id) {
		return review(level(id), level(id).startingDesign()).bottleneck();
	}

	@Test
	void aQueueAndItsWorkerAreTwoChangesSoTheyAreNeverSuggestedAsOne() {
		Level level = level("solo-6");
		Review review = review(level, level.startingDesign());
		assertThat(review.best()).isNull();
		assertThat(review.stronger()).isNull();
		assertThat(new Moves(components, level.complete()).from(level.startingDesign())).isNotEmpty()
			.noneMatch(change -> change.design().nodes().stream().anyMatch(node -> node.type().equals("queue")));

		Design together = design("users>app-server-1", "app-server-1>database-1", "app-server-1>queue-1", "queue-1>worker-1");
		assertThat(DesignCheck.all(together, level.complete(), components)).isEmpty();
		assertThat(score(level, together)).isGreaterThan(score(level, level.startingDesign()));
		assertThat(review(level, together).best().change().node()).isEqualTo("worker-2");
	}

	/** Not only what is suggested, but everything that is tried. */
	@Test
	void everyChangeIsOneComponentOrOneConnection() {
		for (Level level : levels.all()) {
			for (Design start : designs(level)) {
				List<Design> before = new ArrayList<>(List.of(start));
				Review review = review(level, start);
				if (review.stronger() != null) {
					review.stronger().steps().forEach(step -> before.add(step.change().design()));
				}
				for (Design design : before) {
					for (Change change : new Moves(components, level.complete()).from(design)) {
						List<Node> added = without(change.design().nodes(), design.nodes());
						List<Node> removed = without(design.nodes(), change.design().nodes());
						List<Link> connected = without(change.design().links(), design.links());
						List<Link> disconnected = without(design.links(), change.design().links());
						int[] sizes = { added.size(), removed.size() };
						switch (change.kind()) {
							case ADD -> assertThat(sizes).containsExactly(1, 0);
							case REMOVE -> assertThat(sizes).containsExactly(0, 1);
							case SWAP -> {
								assertThat(sizes).containsExactly(1, 1);
								assertThat(removed.getFirst().id()).isEqualTo(change.replaced());
							}
							case CONNECT, DISCONNECT, MOVE -> {
								assertThat(sizes).containsExactly(0, 0);
								assertThat(connected).hasSizeLessThanOrEqualTo(1);
								assertThat(disconnected).hasSizeLessThanOrEqualTo(1);
							}
						}
						if (change.kind() != Kind.SWAP) {
							assertThat(change.replaced()).isNull();
							assertThat(change.connected()).containsExactlyInAnyOrderElementsOf(connected);
							assertThat(change.disconnected()).containsExactlyInAnyOrderElementsOf(disconnected);
						}
					}
				}
			}
		}
	}

	private static <T> List<T> without(List<T> all, List<T> some) {
		return all.stream().filter(one -> !some.contains(one)).toList();
	}

	@Test
	void aFullQueueIsSwappedForAStreamInOneChange() {
		Level level = level("solo-8");
		Step best = review(level, level.startingDesign()).best();
		assertThat(best.change().kind()).isEqualTo(Kind.SWAP);
		assertThat(best.change().node()).isEqualTo("event-stream-1");
		assertThat(best.change().replaced()).isEqualTo("queue-1");
		assertThat(best.after()).isEqualTo(100);
		assertThat(best.change().design().links()).contains(new Link("app-server-1", "event-stream-1"),
				new Link("event-stream-1", "worker-3"));
	}

	@Test
	void anUnfairLineIsNamedAndALimiterIsNotBlamedForLimiting() {
		Level ten = level("solo-10");
		Review.Bottleneck lottery = review(ten, ten.startingDesign()).bottleneck();
		assertThat(lottery.reason()).isEqualTo(Reason.UNFAIR);
		assertThat(lottery.components()).containsExactly("waiting-room-1", "waiting-room-2");

		Level six = level("solo-6");
		Design oneWorker = design("users>app-server-1", "app-server-1>database-1", "app-server-1>queue-1", "queue-1>worker-1");
		Review.Bottleneck slow = review(six, oneWorker).bottleneck();
		assertThat(slow.components()).containsExactly("queue-1");

		Level seven = level("solo-7");
		for (Level.Reference reference : seven.referenceDesigns()) {
			Review review = review(seven, reference.design());
			assertThat(review.bottleneck().components()).noneMatch(id -> id.startsWith("rate-limiter"));
		}
		Design balanced = seven.referenceDesigns().getFirst().design();
		assertThat(mark(review(seven, balanced), "rate-limiter-1").grade()).isEqualTo(Grade.GREAT);
	}

	@Test
	void aMissingReplicaIsSuggested() {
		Level level = level("solo-5");
		Design one = design("users>app-server-1", "app-server-1>database-1", "app-server-1>read-replica-1",
				"database-1>read-replica-1");
		assertThat(review(level, one).best().change().node()).isEqualTo("read-replica-2");
	}

	@Test
	void aComponentThatHurtsIsMarkedDownAndRemoved() {
		Level level = level("solo-5");
		Design extraCaches = design("users>app-server-1", "app-server-1>database-1", "app-server-1>read-replica-1",
				"app-server-1>read-replica-2", "database-1>read-replica-1", "database-1>read-replica-2", "app-server-1>cache-1",
				"app-server-1>cache-2");
		Review review = review(level, extraCaches);
		Mark cache = mark(review, "cache-2");
		assertThat(cache.grade()).isEqualTo(Grade.MISTAKE);
		assertThat(cache.without()).isGreaterThan(score(level, extraCaches));
		assertThat(mark(review, "read-replica-1").grade()).isEqualTo(Grade.GREAT);
		assertThat(review.best().change().kind()).isEqualTo(Kind.REMOVE);
	}

	@Test
	void marksFollowTheLimits() {
		for (Level level : levels.all()) {
			for (Design design : designs(level)) {
				int score = score(level, design);
				Review review = review(level, design);
				assertThat(review.marks()).extracting(Mark::component)
					.containsExactlyElementsOf(design.nodes().stream().map(Node::id).toList());
				for (Mark mark : review.marks()) {
					if (mark.without() == null) {
						assertThat(mark.grade()).isNull();
						continue;
					}
					int gain = mark.without() - score;
					assertThat(mark.grade()).isEqualTo(gain >= 10 ? Grade.BLUNDER
							: gain > 0 ? Grade.MISTAKE : gain > -10 ? Grade.GOOD : Grade.GREAT);
				}
			}
		}
	}

	@Test
	void whatTheDesignCannotRunWithoutIsNotGraded() {
		Level level = level("solo-3");
		assertThat(review(level, level.startingDesign()).marks()).allMatch(mark -> mark.grade() == null);
	}

	@Test
	void removingAComponentConnectsItsNeighbours() {
		Level level = level("solo-4");
		Moves moves = new Moves(components, level.complete());
		Design design = design("users>cdn-1", "cdn-1>app-server-1", "cdn-1>object-storage-1", "app-server-1>database-1");
		Change change = moves.remove(design, design.nodes().getFirst());
		assertThat(moves.isLegal(change)).isTrue();
		// Users may not go to object storage directly, so the server fetches the files.
		assertThat(change.connected()).containsExactly(new Link("app-server-1", "object-storage-1"),
				new Link("users", "app-server-1"));
	}

	@Test
	void aDesignNothingImprovesGetsAnHonestAnswer() {
		Level level = level("solo-3");
		Design twoCaches = level.referenceDesigns().getLast().design();
		Review review = review(level, twoCaches);
		assertThat(review.best()).isNull();
		assertThat(review.stronger()).isNull();
		int score = score(level, twoCaches);
		assertThat(new Moves(components, level.complete()).from(twoCaches)).isNotEmpty()
			.allMatch(change -> score(level, change.design()) <= score);
	}

	@Test
	void theBottleneckIsTheCauseAndNotWhereRequestsFail() {
		Level three = level("solo-3");
		Review.Bottleneck slowDatabase = review(three, three.startingDesign()).bottleneck();
		assertThat(slowDatabase.components()).containsExactly("database-1");
		assertThat(slowDatabase.reason()).isEqualTo(Reason.OVERLOADED);
		assertThat(slowDatabase.startedBy()).isNull();

		Review.Bottleneck restart = review(three, three.referenceDesigns().getFirst().design()).bottleneck();
		assertThat(restart.components()).containsExactly("database-1");
		assertThat(restart.startedBy()).isEqualTo("cache-1");

		Level two = level("solo-2");
		assertThat(review(two, two.startingDesign()).bottleneck().components()).containsExactly("app-server-1");
	}

	@Test
	void theBottleneckNamesNoComponentWhenThereIsNoneToBlame() {
		Level one = level("solo-1");
		assertThat(review(one, one.referenceDesigns().getFirst().design()).bottleneck()).isNull();

		Level four = level("solo-4");
		Design files = design("users>cdn-1", "cdn-1>app-server-1", "cdn-1>object-storage-1", "app-server-1>database-1");
		Review.Bottleneck distance = review(four, files).bottleneck();
		assertThat(distance.reason()).isEqualTo(Reason.FAR);
		assertThat(distance.components()).isEmpty();
	}

	@Test
	void theBottleneckNeverCountsMoreThanWasLost() {
		for (Level level : levels.all()) {
			for (Design design : designs(level)) {
				Review.Bottleneck bottleneck = review(level, design).bottleneck();
				if (bottleneck != null) {
					assertThat(bottleneck.requests()).isPositive().isLessThanOrEqualTo(bottleneck.allRequests() + 0.001);
				}
			}
		}
	}

	@Test
	void theSameDesignGetsTheSameReviewInAnyBuildOrder() {
		for (Level level : levels.all()) {
			for (Design design : designs(level)) {
				Design reversed = new Design(design.nodes().reversed(), design.links().reversed());
				Review first = review(level, design);
				assertThat(review(level, design)).isEqualTo(first);
				Review second = review(level, reversed);
				assertThat(second.bottleneck()).isEqualTo(first.bottleneck());
				assertThat(second.marks()).containsExactlyInAnyOrderElementsOf(first.marks());
				assertThat(signatures(second)).isEqualTo(signatures(first));
			}
		}
	}

	/** A review runs only one of them, so this has to hold for every change it looks at. */
	@Test
	void designsWithTheSameShapeGetTheSameScore() {
		int shared = 0;
		for (Level level : levels.all()) {
			for (Design design : designs(level)) {
				Map<String, List<Design>> byShape = new Moves(components, level.complete()).from(design)
					.stream()
					.map(Change::design)
					.collect(Collectors.groupingBy(changed -> engine.shape(changed, level.complete())));
				for (List<Design> same : byShape.values()) {
					shared += same.size() - 1;
					assertThat(same).extracting(changed -> score(level, changed)).as(level.id()).containsOnly(score(level, same.getFirst()));
				}
			}
		}
		assertThat(shared).as("otherwise it is of no use").isGreaterThan(100);
	}

	@Test
	void onlyNamesThatDecideSomethingArePartOfTheShape() {
		Level level = level("solo-3");
		String one = engine.shape(design("users>load-balancer-1", "load-balancer-1>app-server-1", "load-balancer-1>app-server-2", "app-server-1>cache-1",
				"app-server-1>database-1", "app-server-2>database-1"), level.complete());
		assertThat(engine.shape(design("users>load-balancer-1", "load-balancer-1>app-server-7", "load-balancer-1>app-server-2", "app-server-2>cache-3",
				"app-server-7>database-4", "app-server-2>database-4"), level.complete())).isEqualTo(one);
		assertThat(engine.shape(design("users>load-balancer-1", "load-balancer-1>app-server-1", "load-balancer-1>app-server-2", "app-server-1>cache-1",
				"app-server-2>cache-1", "app-server-1>database-1", "app-server-2>database-1"), level.complete())).isNotEqualTo(one);
		// Which records a database has depends on its number.
		assertThat(engine.shape(design("users>app-server-1", "app-server-1>sharding-1", "sharding-1>database-1", "sharding-1>database-2", "database-1>read-replica-1"),
				level.complete()))
			.isNotEqualTo(engine.shape(design("users>app-server-1", "app-server-1>sharding-1", "sharding-1>database-1", "sharding-1>database-2",
					"database-2>read-replica-1"), level.complete()));
	}

	@Test
	void aReviewTakesUnderASecond() {
		for (Level level : levels.all()) {
			for (Design design : designs(level)) {
				long start = System.nanoTime();
				review(level, design);
				assertThat(Duration.ofNanos(System.nanoTime() - start)).as(level.id()).isLessThan(Duration.ofSeconds(1));
			}
		}
	}

	private static List<Design> designs(Level level) {
		List<Design> all = new ArrayList<>(level.referenceDesigns().stream().map(Level.Reference::design).toList());
		if (!level.startingDesign().nodes().isEmpty()) {
			all.add(level.startingDesign());
		}
		return all;
	}

	private static List<String> signatures(Review review) {
		return review.stronger() == null ? List.of()
				: review.stronger().steps().stream().map(step -> step.change().signature() + step.after()).toList();
	}

	private static Mark mark(Review review, String component) {
		return review.marks().stream().filter(mark -> mark.component().equals(component)).findFirst().orElseThrow();
	}

	private static Level level(String id) {
		return levels.find(id).orElseThrow();
	}

	private static int score(Level level, Design design) {
		return engine.run(design, level.complete(), level.seed()).score().total();
	}

	private static Review review(Level level, Design design) {
		return reviewer.review(design, level.complete(), level.seed(),
				engine.run(design, level.complete(), level.seed()));
	}

	/** Links are written "from>to", and a node's type is its id without the number. */
	private static Design design(String... links) {
		List<Link> all = new ArrayList<>();
		List<Node> nodes = new ArrayList<>();
		for (String link : links) {
			String[] ends = link.split(">");
			all.add(new Link(ends[0], ends[1]));
			for (String id : ends) {
				Node node = new Node(id, id.replaceAll("-\\d+$", ""));
				if (!id.equals(Design.USERS) && !nodes.contains(node)) {
					nodes.add(node);
				}
			}
		}
		return new Design(nodes, all);
	}
}
