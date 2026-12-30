package game.play;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import game.engine.Attacks;
import game.engine.Attacks.Attack;
import game.engine.Balance;
import game.engine.Design;
import game.engine.Engine;
import game.engine.Problem.Effect;
import game.engine.Result.Score;
import game.problem.Cases;
import game.problem.Level;
import game.problem.Mode;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Two real players: separate browsers with their own cookies and connections, against a real server and real PostgreSQL. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class LiveApiTest {

	/** The same rules with less waiting. */
	@TestConfiguration
	static class Impatient {

		@Bean
		@Primary
		Balance impatient(@Qualifier("balance") Balance all) {
			Balance.Live live = all.live();
			return new Balance(all.goalPoints(), all.costPoints(), all.failurePoints(), all.goalFloor(), all.stars(), all.busyAt(), all.strugglingAt(),
					all.slowestAt(), all.timeoutMs(), all.retryShare(), all.upShare(), all.review(), all.progress(), all.casual(), all.ranked(),
					new Balance.Live(2, live.ratingWithin(), live.skillWithin(), live.savedSkillWithin(), 3, 1, 2), all.quick(), all.attacks(), all.breaker(), all.scaling(),
					all.shedding(), all.failover(), all.crate(), all.social());
		}
	}

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private JdbcClient db;

	@Autowired
	private JsonMapper json;

	@Autowired
	private Cases cases;

	@Autowired
	private Balance balance;

	@Autowired
	private Matches matches;

	@Autowired
	private Attempts attempts;

	@Autowired
	private Live live;

	@Autowired
	private TransactionTemplate together;

	@Autowired
	private QuickFire quickFire;

	@Autowired
	private Attacks attacks;

	@Autowired
	private Engine engine;

	private final HttpClient client = HttpClient.newHttpClient();

	private final List<Tab> tabs = new ArrayList<>();

	@BeforeEach
	void clean() {
		db.sql("truncate sign_in_try, spring_session_attributes, spring_session, daily_answer, casual_match, attempt, account, guest cascade").update();
	}

	@AfterEach
	void closeAll() {
		tabs.forEach(tab -> tab.socket.abort());
	}

	/** One player, with the cookies of one browser. */
	private class Player {

		private final String mode;

		private String cookies = "";

		private UUID guest;

		private String match;

		Player(String mode) {
			this.mode = mode;
		}

		HttpResponse<String> send(String path, Object body) {
			HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api" + path)).header("Cookie", cookies);
			if (body != null) {
				request.header("Content-Type", "application/json").POST(BodyPublishers.ofString(json.writeValueAsString(body)));
			}
			HttpResponse<String> response = client.sendAsync(request.build(), BodyHandlers.ofString()).join();
			for (String cookie : response.headers().allValues("set-cookie")) {
				String pair = cookie.split(";")[0];
				if (pair.startsWith("guest=") && pair.length() > 6) {
					guest = UUID.fromString(pair.substring(6));
				}
				cookies = pair;
			}
			return response;
		}

		JsonNode ok(String path, Object body) {
			HttpResponse<String> response = send(path, body);
			assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
			return json.readTree(response.body());
		}

		void refused(String path, Object body, int status, String code) {
			HttpResponse<String> response = send(path, body);
			assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
			assertThat(json.readTree(response.body()).at("/issues/0/code").asString()).isEqualTo(code);
		}

		/** Signed in, with Ranked open. */
		Player account(String name) {
			ok("/account/sign-up", Map.of("name", name, "password", "correct horse"));
			guest = db.sql("select guest_id from account where name = ?").param(name).query(UUID.class).single();
			attempts.save(guest, "solo-5", cases.of(Mode.RANKED).getFirst().startingDesign(), new Score(50, 1, 0, 0, 0));
			return this;
		}

		Tab search() {
			assertThat(ok("/" + mode + "/join", Map.of()).get("open").isNull()).isTrue();
			return new Tab(this, "/live/" + mode);
		}

		Tab attend() {
			return new Tab(this, "/live/" + mode + "/" + match);
		}

		/** What the search ended with. */
		void meet(Tab search) {
			String[] found = search.next().split(" ");
			assertThat(found[0]).isEqualToIgnoringCase(mode);
			match = found[1];
		}

		JsonNode show() {
			return ok("/" + mode + "/" + match, null);
		}

		String phase() {
			return show().get("phase").asString();
		}

		String opponent() {
			return show().at("/opponent/status").asString();
		}

		JsonNode submit(Object design) {
			return ok("/" + mode + "/" + match + "/submit", design);
		}

		void isDecided(String outcome, String reason) {
			JsonNode result = show().get("result");
			assertThat(result.get("outcome").asString() + " " + result.get("reason").asString()).isEqualTo(outcome + " " + reason);
		}
	}

	/** One connection. */
	private class Tab implements WebSocket.Listener {

		private final BlockingQueue<String> signals = new LinkedBlockingQueue<>();

		private final CompletableFuture<Integer> closed = new CompletableFuture<>();

		private final WebSocket socket;

		Tab(Player player, String path) {
			this(player, path, "http://localhost:" + port);
		}

		Tab(Player player, String path, String origin) {
			socket = client.newWebSocketBuilder()
				.header("Cookie", player.cookies)
				.header("Origin", origin)
				.buildAsync(URI.create("ws://localhost:" + port + "/api" + path), this)
				.join();
			tabs.add(this);
		}

		@Override
		public CompletionStage<?> onText(WebSocket socket, CharSequence signal, boolean last) {
			signals.add(signal.toString());
			socket.request(1);
			return null;
		}

		@Override
		public CompletionStage<?> onClose(WebSocket socket, int code, String reason) {
			closed.complete(code);
			return null;
		}

		String next() {
			try {
				String signal = signals.poll(8, TimeUnit.SECONDS);
				assertThat(signal).as("a signal").isNotNull();
				return signal;
			}
			catch (InterruptedException stopped) {
				throw new IllegalStateException(stopped);
			}
		}

		void close() {
			socket.sendClose(WebSocket.NORMAL_CLOSURE, "").join();
		}
	}

	private static void until(BooleanSupplier happened) {
		long end = System.nanoTime() + Duration.ofSeconds(10).toNanos();
		while (!happened.getAsBoolean()) {
			assertThat(System.nanoTime()).as("still waiting").isLessThan(end);
			try {
				Thread.sleep(50);
			}
			catch (InterruptedException stopped) {
				throw new IllegalStateException(stopped);
			}
		}
	}

	private record Pair(Player one, Player other, Tab ones, Tab others) {
	}

	/** Two players who have found each other and are at their match. */
	private Pair together(Player one, Player other) {
		Tab first = one.search();
		Tab second = other.search();
		one.meet(first);
		other.meet(second);
		return new Pair(one, other, one.attend(), other.attend());
	}

	private Pair casual() {
		return together(new Player("casual"), new Player("casual"));
	}

	private void change(String what) {
		// In the order that the server locks them in.
		db.sql("update casual_match set " + what + " where id in (select id from casual_match where outcome is null order by id for update)").update();
	}

	private Pair building(Pair pair) {
		change("pick_at = pick_at - interval '61 seconds', build_at = build_at - interval '61 seconds'");
		until(() -> pair.one.opponent().equals("BUILDING") && pair.other.opponent().equals("BUILDING"));
		return pair;
	}

	private void runOutOfTime(Player player) {
		change("ends_at = now() + interval '300 milliseconds'");
		until(() -> player.phase().equals("OVER"));
	}

	private Level caseOf(Player player) {
		return cases.find(Mode.valueOf(player.mode.toUpperCase()), db.sql("select case_id from casual_match where id = ?::uuid").param(player.match).query(String.class).single())
			.orElseThrow();
	}

	private Design good(Player player) {
		return caseOf(player).referenceDesigns().getFirst().design();
	}

	private Design poor(Player player) {
		return caseOf(player).startingDesign();
	}

	@Test
	void twoGuestsPlayAWholeMatch() {
		Pair pair = casual();
		Player ann = pair.one;
		Player ben = pair.other;
		assertThat(ann.match).isNotEqualTo(ben.match);
		assertThat(ann.phase()).isEqualTo("READ");
		until(() -> ann.opponent().equals("READING"));
		assertThat(ann.show().get("problem")).isEqualTo(ben.show().get("problem"));
		assertThat(db.sql("select count(distinct (seed, case_id, build_at, ends_at)) from casual_match where kind = 'LIVE'").query(Integer.class).single())
			.isEqualTo(1);
		building(pair);

		ann.ok("/casual/" + ann.match + "/test", good(ann));
		assertThat(ben.opponent()).isEqualTo("TESTING");
		assertThat(ben.show().get("testsLeft").asInt()).isEqualTo(2);

		JsonNode waiting = ann.submit(good(ann));
		assertThat(waiting.get("phase").asString()).isEqualTo("WAIT");
		assertThat(waiting.get("design")).isEqualTo(json.valueToTree(good(ann)));
		assertThat(waiting.get("result").isNull()).isTrue();
		assertThat(waiting.get("msLeft").asLong()).isPositive();
		assertThat(ben.opponent()).isEqualTo("DONE");
		ann.refused("/casual/" + ann.match + "/submit", poor(ann), 409, "submitted");
		ann.refused("/casual/" + ann.match + "/test", poor(ann), 409, "submitted");
		String seenByBen = ben.show().toString();
		assertThat(seenByBen).doesNotContain(ann.match, ann.guest.toString(), "score", "seed", "failures", "referenceDesigns", "LIVE", "rival");
		assertThat(ben.show().get("design").isNull()).isTrue();

		pair.ones.signals.clear();
		JsonNode bens = ben.submit(poor(ben)).get("result");
		assertThat(pair.ones.next()).isEqualTo("changed");
		JsonNode anns = ann.show().get("result");
		assertThat(anns.get("outcome").asString()).isEqualTo("WIN");
		assertThat(bens.get("outcome").asString()).isEqualTo("LOSS");
		assertThat(anns.get("you")).isEqualTo(bens.get("opponent"));
		assertThat(anns.get("opponent")).isEqualTo(bens.get("you"));
		assertThat(ann.show().get("result")).isEqualTo(anns);
		int start = balance.casual().startSkill();
		int step = balance.casual().skillStep();
		assertThat(List.of(matches.skill(ann.guest), matches.skill(ben.guest))).containsExactly(start + step, start - step);
		assertThat(anns.get("badge").asString()).isEqualTo("first-casual-win");
	}

	@Test
	void manyWhoSearchAtOnceMeetInPairs() {
		List<Player> players = IntStream.range(0, 8).mapToObj(i -> new Player("casual")).toList();
		List<CompletableFuture<Void>> all = players.stream().map(player -> CompletableFuture.runAsync(() -> player.meet(player.search()))).toList();
		all.forEach(CompletableFuture::join);
		assertThat(db.sql("select count(*) from casual_match").query(Integer.class).single()).isEqualTo(8);
		assertThat(db.sql("""
				select count(*) from casual_match one join casual_match other on other.id = one.rival_match
				where other.rival_match = one.id and other.guest_id <> one.guest_id and other.seed = one.seed""").query(Integer.class).single()).isEqualTo(8);
		assertThat(new HashSet<>(players.stream().map(player -> player.match).toList())).hasSize(8);
	}

	@Test
	void whoeverStopsSearchingIsNotFound() {
		Player gone = new Player("casual");
		gone.search().close();
		Player alone = new Player("casual");
		alone.meet(alone.search());
		assertThat(db.sql("select kind from casual_match").query(String.class).list()).containsExactly("BOT");
		assertThat(gone.ok("/casual", null).get("open").isNull()).isTrue();
	}

	@Test
	void twoTabsOfOnePlayerNeverMeetEachOther() {
		Player ann = new Player("casual");
		Tab first = ann.search();
		Tab second = ann.search();
		first.close();
		Player ben = new Player("casual");
		ben.meet(ben.search());
		ann.meet(second);
		assertThat(db.sql("select count(*) from casual_match where kind = 'LIVE'").query(Integer.class).single()).isEqualTo(2);

		Tab one = ann.attend();
		Tab other = ann.attend();
		ben.attend();
		until(() -> ben.opponent().equals("READING"));
		one.close();
		pause(500);
		assertThat(ben.opponent()).isEqualTo("READING");
		other.close();
		until(() -> ben.opponent().equals("AWAY"));
	}

	@Test
	void nobodyIsAwayWhileTheirPageIsStillConnecting() {
		Player ann = new Player("casual");
		Player ben = new Player("casual");
		Tab first = ann.search();
		Tab second = ben.search();
		ann.meet(first);
		ben.meet(second);
		assertThat(ann.opponent()).isEqualTo("READING");
		until(() -> ann.opponent().equals("AWAY"));
		Tab tab = ben.attend();
		until(() -> ann.opponent().equals("READING"));
		tab.close();
		until(() -> ann.opponent().equals("AWAY"));
	}

	/** Not the same as still connecting, however early it is. */
	@Test
	void whoeverWasThereAndLeftIsAwayAtOnce() {
		Pair pair = casual();
		until(() -> gone(pair.other) == null);
		pair.others.close();
		until(() -> gone(pair.other) != null);
		assertThat(pair.one.opponent()).isEqualTo("AWAY");
	}

	private Object gone(Player player) {
		return db.sql("select gone_at from casual_match where id = ?::uuid").param(player.match).query().singleRow().get("gone_at");
	}

	private static void pause(int ms) {
		try {
			Thread.sleep(ms);
		}
		catch (InterruptedException stopped) {
			throw new IllegalStateException(stopped);
		}
	}

	@Test
	void aSearchIsForOneModeAndEndsWithTheMatch() {
		Player ann = new Player("ranked").account("ann");
		ann.search();
		until(() -> ann.send("/casual/join", Map.of()).statusCode() == 409); // the search begins just after the connection
		ann.refused("/casual/join", Map.of(), 409, "searching");
		until(() -> !ann.ok("/ranked/join", Map.of()).get("open").isNull());
		ann.refused("/live/ranked", null, 426, "no_socket");
		assertThat(ann.ok("/casual/join", Map.of()).at("/open/mode").asString()).isEqualTo("RANKED");
	}

	@Test
	void aSavedCasualDesignComesBeforeABot() {
		Pair pair = building(casual());
		pair.one.submit(good(pair.one));
		pair.other.submit(poor(pair.other));
		String played = db.sql("select case_id from casual_match limit 1").query(String.class).single();
		Player next = new Player("casual");
		// Their first case is the one that was just played.
		next.meet(next.search());
		assertThat(db.sql("select kind from casual_match where case_id = ? and guest_id = ?").params(played, next.guest).query(String.class).list())
			.containsExactly("SAVED");
		assertThat(next.show().at("/opponent/name").asString()).isEqualTo("Guest");
		assertThat(next.show().toString()).doesNotContain("SAVED");
	}

	@Test
	void comingBackInTimeGoesOnWithTheSameMatch() {
		Pair pair = building(casual());
		Player ann = pair.one;
		ann.ok("/casual/" + ann.match + "/test", good(ann));
		pair.ones.socket.abort();
		until(() -> pair.other.opponent().equals("AWAY"));
		assertThat(ann.show().get("connected").asBoolean()).isFalse();
		assertThat(pair.other.show().get("connected").asBoolean()).isTrue();
		assertThat(pair.other.show().at("/opponent/msToReturn").asLong()).isBetween(1L, 3000L);
		assertThat(ann.ok("/casual", null).at("/open/match").asString()).isEqualTo(ann.match);
		long left = ann.show().get("msLeft").asLong();
		ann.attend();
		until(() -> !pair.other.opponent().equals("AWAY"));
		pause(3500); // longer than there was to come back
		JsonNode back = ann.show();
		assertThat(back.get("phase").asString()).isEqualTo("BUILD");
		assertThat(back.get("testsLeft").asInt()).isEqualTo(1);
		assertThat(back.get("msLeft").asLong()).as("the clock ran on").isLessThan(left - 3000);
		ann.submit(good(ann));
		pair.other.submit(poor(pair.other));
		ann.isDecided("WIN", "SCORE");
		pair.other.isDecided("LOSS", "SCORE");
	}

	@Test
	void stayingAwayTooLongLosesOnce() {
		Player ann = new Player("ranked").account("ann");
		Player ben = new Player("ranked").account("ben");
		Pair pair = together(ann, ben);
		pair.others.signals.clear();
		pair.ones.socket.abort();
		until(() -> ben.phase().equals("OVER"));
		ben.isDecided("WIN", "THEY_LEFT");
		ann.isDecided("LOSS", "LEFT");
		assertThat(ben.show().at("/result/you").isNull() && ben.show().at("/result/opponent").isNull()).isTrue();
		assertThat(ben.show().at("/result/crate").isNull()).as("nothing was built").isTrue();
		assertThat(List.of(matches.rating(ann.guest), matches.rating(ben.guest))).containsExactly(776, 832);
		JsonNode missed = ann.ok("/ranked", null).get("missed");
		assertThat(missed.get("reason").asString()).isEqualTo("LEFT");
		ann.attend(); // too late
		live.goOn();
		pause(300);
		assertThat(List.of(matches.rating(ann.guest), matches.rating(ben.guest))).containsExactly(776, 832);
		assertThat(ben.ok("/profile", null).at("/recent/0/opponentScore").isNull()).isTrue();
	}

	@Test
	void leavingAfterSubmittingStillCounts() {
		Pair pair = building(casual());
		pair.one.submit(good(pair.one));
		pair.ones.close();
		until(() -> pair.other.phase().equals("OVER"));
		pair.one.isDecided("LOSS", "LEFT");
		pair.other.isDecided("WIN", "THEY_LEFT");
		assertThat(pair.other.show().at("/result/opponent/design")).isEqualTo(json.valueToTree(good(pair.one)));
		assertThat(pair.one.ok("/casual", null).at("/missed/reason").asString()).isEqualTo("LEFT");
	}

	@Test
	void aConnectionThatDoesNotAnswerIsGone() {
		Pair pair = building(casual());
		// Answers nothing from here on, like a phone that froze the page. The connection itself stays open.
		WebSocket.Listener frozen = new WebSocket.Listener() {
			@Override
			public void onOpen(WebSocket socket) {
			}
		};
		WebSocket socket = client.newWebSocketBuilder()
			.header("Cookie", pair.one.cookies)
			.buildAsync(URI.create("ws://localhost:" + port + "/api/live/casual/" + pair.one.match), frozen)
			.join();
		pair.ones.close();
		pause(300);
		assertThat(pair.other.opponent()).isEqualTo("BUILDING");
		until(() -> pair.other.opponent().equals("AWAY"));
		socket.abort();
	}

	@Test
	void whoeverSubmitsNothingInTimeLoses() {
		Pair pair = building(casual());
		pair.one.submit(poor(pair.one));
		runOutOfTime(pair.one);
		pair.one.isDecided("WIN", "THEIR_TIME");
		pair.other.isDecided("LOSS", "TIME");
		assertThat(pair.one.ok("/casual/" + pair.one.match + "/review", null).get("marks").isEmpty()).isFalse();
		pair.other.refused("/casual/" + pair.other.match + "/review", null, 409, "no_review");
		assertThat(pair.other.show().at("/result/opponent").isNull()).isFalse();

		db.sql("truncate casual_match cascade").update();
		Pair idle = building(casual());
		runOutOfTime(idle.one);
		idle.one.isDecided("LOSS", "BOTH_TIME");
		idle.other.isDecided("LOSS", "BOTH_TIME");
	}

	@Test
	void submittingAtTheDeadlineEndsTheMatchOnceAndTheSameForBoth() {
		for (int i = 0; i < 4; i++) {
			db.sql("truncate casual_match cascade").update();
			Pair pair = building(casual());
			change("ends_at = now() + interval '150 milliseconds'");
			pause(110 + 15 * i);
			CompletableFuture<Integer> one = CompletableFuture.supplyAsync(() -> pair.one.send("/casual/" + pair.one.match + "/submit", good(pair.one)).statusCode());
			CompletableFuture<Integer> other = CompletableFuture.supplyAsync(() -> pair.other.send("/casual/" + pair.other.match + "/submit", good(pair.other)).statusCode());
			boolean oneIn = one.join() == 200;
			boolean otherIn = other.join() == 200;
			if (oneIn && otherIn) {
				assertThat(pair.one.phase() + pair.other.phase()).isEqualTo("QUICKQUICK");
				continue;
			}
			until(() -> pair.one.phase().equals("OVER"));
			String ending = pair.one.show().at("/result/outcome").asString() + " " + pair.other.show().at("/result/outcome").asString();
			assertThat(ending).isEqualTo( oneIn ? "WIN LOSS" : otherIn ? "LOSS WIN" : "LOSS LOSS");
			assertThat(matches.skill(pair.one.guest) - balance.casual().startSkill()).isIn(-50, 50);
		}
	}

	/** Both submit the same design, so the scores are level. */
	private Pair level(Pair pair) {
		building(pair);
		pair.one.submit(good(pair.one));
		assertThat(pair.other.submit(good(pair.other)).get("phase").asString()).isEqualTo("QUICK");
		return pair;
	}

	/** Lets this question be open for a second already. */
	private void open(int question) {
		change("quick_at = now() - interval '" + (quickFire.opensAfterSeconds(question) + 1) + " seconds'");
	}

	private JsonNode answer(Player player, int question, int choice) {
		return player.ok("/" + player.mode + "/" + player.match + "/answer", Map.of("question", question, "choice", choice));
	}

	private int right(Player player, int question) {
		var row = db.sql("select questions ->> ? as id, seed from casual_match where id = ?::uuid").params(question, player.match).query().singleRow();
		return quickFire.ask((String) row.get("id"), (Long) row.get("seed")).right();
	}

	@Test
	void levelScoresGoToQuickFireAndTheRatingFollows() {
		Player ann = new Player("ranked").account("ann");
		Player ben = new Player("ranked").account("ben");
		Pair pair = level(together(ann, ben));
		assertThat(ann.show().get("phase").asString()).isEqualTo("QUICK");
		assertThat(ann.show().at("/quick/score").asInt()).isEqualTo(ann.show().at("/quick/opponentScore").asInt());
		ann.refused("/ranked/" + ann.match + "/answer", Map.of("question", 0, "choice", 0), 409, "not_open");

		open(0);
		assertThat(ann.show().at("/quick/asked/0/question")).isEqualTo(ben.show().at("/quick/asked/0/question"));
		assertThat(ann.show().at("/quick/asked/0/options")).isEqualTo(ben.show().at("/quick/asked/0/options"));
		int right = right(ann, 0);
		int wrong = (right + 1) % 4;
		pair.others.signals.clear();
		answer(ann, 0, right);
		assertThat(answer(ann, 0, wrong).at("/quick/asked/0/yours").asInt()).as("the first answer stays").isEqualTo(right);
		answer(ben, 0, wrong);
		pause(200);
		JsonNode seen = ben.show().at("/quick/asked/0");
		assertThat(List.of(seen.get("theirs").isNull(), seen.get("right").isNull(), seen.get("why").isNull(), seen.get("point").isNull())).containsOnly(true);
		assertThat(pair.others.signals).as("only about their own answer").hasSizeLessThanOrEqualTo(1);
		ann.refused("/ranked/" + ann.match + "/answer", Map.of("question", 1, "choice", 0), 409, "not_open");
		ann.refused("/ranked/" + ann.match + "/answer", Map.of("question", 3, "choice", 0), 422, "bad_answer");
		ann.refused("/ranked/" + ann.match + "/answer", Map.of("question", 0, "choice", 4), 422, "bad_answer");

		open(1); // the answers to the first one are out
		assertThat(ben.show().at("/quick/asked/0/point").asString()).isEqualTo("THEM");
		assertThat(ann.show().at("/quick/asked/0/point").asString()).isEqualTo("YOU");
		answer(ann, 1, right(ann, 1));
		pause(60);
		pair.others.socket.abort(); // a new connection gets the same question with the time that is left
		ben.attend();
		assertThat(ben.show().at("/quick/asked/1/yours").isNull()).isTrue();
		assertThat(ben.show().get("msLeft").asLong()).isBetween(5_000L, 14_000L);
		answer(ben, 1, right(ben, 1));

		open(2); // nobody answers
		change("quick_at = now() - interval '1 hour'");
		until(() -> ann.phase().equals("OVER"));
		ann.isDecided("WIN", "QUICK");
		ben.isDecided("LOSS", "QUICK");
		assertThat(ann.show().at("/quick/asked/1/point").asString()).as("both right, and faster").isEqualTo("YOU");
		assertThat(ann.show().at("/quick/asked/2/point").asString()).isEqualTo("NOBODY");
		assertThat(List.of(matches.rating(ann.guest), matches.rating(ben.guest))).containsExactly(832, 776);
		ann.refused("/ranked/" + ann.match + "/answer", Map.of("question", 2, "choice", 0), 409, "over");
	}

	@Test
	void quickFireThatIsLevelIsADraw() {
		Pair pair = level(casual());
		for (int question = 0; question < 2; question++) {
			open(question);
			Player winner = question == 0 ? pair.one : pair.other;
			answer(winner, question, right(winner, question));
		}
		change("quick_at = now() - interval '1 hour'");
		pair.one.isDecided("DRAW", "QUICK_EVEN");
		pair.other.isDecided("DRAW", "QUICK_EVEN");
		assertThat(matches.skill(pair.one.guest)).isEqualTo(balance.casual().startSkill());
	}

	@Test
	void leavingDuringQuickFireLoses() {
		Pair pair = level(casual());
		pair.ones.close();
		until(() -> pair.other.opponent().equals("AWAY"));
		until(() -> pair.other.phase().equals("OVER"));
		pair.other.isDecided("WIN", "THEY_LEFT");
		pair.one.isDecided("LOSS", "LEFT");
	}

	/** Two players in Arena 4 who submitted, so it is time to attack. */
	private Pair attacking(boolean sameDesign) {
		Player ann = new Player("ranked").account("ann");
		Player ben = new Player("ranked").account("ben");
		reach(ann, 1250, 4);
		reach(ben, 1240, 4);
		Pair pair = building(together(ann, ben));
		assertThat(ann.show().get("testsLeft").asInt()).isEqualTo(3);
		change("picks = '[\"load-balancer\", \"cache\", \"object-storage\", \"circuit-breaker\"]'");
		assertThat(ann.submit(good(ann)).get("phase").asString()).isEqualTo("WAIT");
		assertThat(ann.show().get("attack").isNull()).as("nothing to see until both are in").isTrue();
		if (!sameDesign) {
			change("picks = '[\"load-balancer\", \"read-replica\", \"object-storage\", \"cache\"]'");
		}
		assertThat(ben.submit(sameDesign ? good(ben) : replicas(ben)).get("phase").asString()).isEqualTo("ATTACK");
		return pair;
	}

	private Design replicas(Player player) {
		return caseOf(player).referenceDesigns().get(1).design();
	}

	private static Map<String, Object> hit(String effect, String node) {
		Map<String, Object> attack = new HashMap<>();
		attack.put("effect", effect);
		attack.put("node", node);
		return attack;
	}

	private JsonNode attack(Player player, boolean ready, Object... hits) {
		return player.ok("/ranked/" + player.match + "/attack", Map.of("attacks", List.of(hits), "ready", ready));
	}

	@Test
	void bothAttackTheOthersDesignAndNeitherSeesItComing() {
		Pair pair = attacking(false);
		Player ann = pair.one;
		Player ben = pair.other;
		JsonNode seen = ann.show();
		assertThat(seen.at("/attack/design")).isEqualTo(json.valueToTree(replicas(ben)));
		assertThat(seen.get("design")).isEqualTo(json.valueToTree(good(ann)));
		assertThat(seen.get("msLeft").asLong()).isBetween(50_000L, 60_000L);
		assertThat(seen.get("result").isNull()).isTrue();
		assertThat(ben.opponent()).isEqualTo("ATTACKING");

		String path = "/ranked/" + ann.match + "/attack";
		for (List<Object> bad : List.<List<Object>>of(List.of(hit("SLOW", "circuit-breaker-1")), List.of(hit("KILL", "circuit-breaker-1")), // that one is Ann's own
				List.of(hit("KILL", "load-balancer-1")), List.of(hit("KILL", null)), List.of(hit("SPIKE", null), hit("SPIKE", null)),
				List.of(hit("SPIKE", null), hit("HOT_KEY", null), hit("SLOW", "database-1")))) {
			ann.refused(path, Map.of("attacks", bad, "ready", false), 422, "bad_attacks");
		}
		ann.refused(path, Map.of("attacks", List.of(hit("SPIKE", null)), "ready", true), 422, "bad_attacks");
		assertThat(ann.send(path, Map.of("attacks", List.of(hit("EXPLODE", null)), "ready", false)).statusCode()).isEqualTo(400);

		pair.others.signals.clear();
		attack(ann, false, hit("SPIKE", null));
		attack(ann, false, hit("SLOW", "database-1"));
		pause(200);
		assertThat(pair.others.signals).as("Ben is not told about a choice").isEmpty();
		assertThat(ann.show().at("/attack/chosen/0/effect").asString()).as("still there after a reload").isEqualTo("SLOW");
		attack(ann, true, hit("SLOW", "database-1"), hit("KILL", "read-replica-2"));
		assertThat(attack(ann, true, hit("SLOW", "database-1"), hit("KILL", "read-replica-2")).at("/attack/ready").asBoolean()).as("sent twice").isTrue();
		ann.refused(path, Map.of("attacks", List.of(hit("SPIKE", null)), "ready", false), 409, "attacks_final");
		assertThat(pair.others.next()).isNotNull();
		assertThat(ben.opponent()).isEqualTo("DONE");
		String shown = json.writeValueAsString(ben.show());
		assertThat(shown).doesNotContain("opponentAttacks", "\"score\"", "circuit-breaker-1\"},{\"effect\":\"KILL\",\"node\":\"read-replica-2");
		assertThat(ben.show().at("/attack/chosen").size()).isZero();

		attack(ben, true, hit("KILL", "circuit-breaker-1"), hit("SPIKE", null));
		until(() -> !ann.phase().equals("ATTACK"));
		change("quick_at = now() - interval '1 hour'");
		JsonNode mine = ann.show().get("result");
		JsonNode theirs = ben.show().get("result");
		assertThat(mine.get("you")).isEqualTo(theirs.get("opponent"));
		assertThat(mine.get("opponent")).isEqualTo(theirs.get("you"));
		assertThat(mine.at("/you/attacked/hits/0/node").asString()).isEqualTo("circuit-breaker-1");
		assertThat(mine.at("/opponent/attacked/hits/1/node").asString()).isEqualTo("read-replica-2");
		Level level = caseOf(ann);
		long seed = db.sql("select seed from casual_match where id = ?::uuid").param(ann.match).query(Long.class).single();
		int total = attacks.total(engine.run(good(ann), level.complete(), seed),
				attacks.run(good(ann), level.complete(), seed, List.of(new Attack(Effect.KILL, "circuit-breaker-1"), new Attack(Effect.SPIKE, null))));
		assertThat(mine.at("/you/total").asInt()).isEqualTo(total).isNotEqualTo(mine.at("/you/score/total").asInt());
		assertThat(db.sql("select score from casual_match where id = ?::uuid").param(ann.match).query(Integer.class).single()).isEqualTo(total);
		assertThat(db.sql("select opponent_score from casual_match where id = ?::uuid").param(ben.match).query(Integer.class).single()).isEqualTo(total);
		for (String side : List.of("you", "opponent")) {
			JsonNode shownSide = mine.get(side);
			double survived = shownSide.at("/attacked/hits/0/survived").asDouble() + shownSide.at("/attacked/hits/1/survived").asDouble();
			assertThat(shownSide.at("/attacked/points").asDouble()).as("10 for each attack").isCloseTo(10 * survived, within(0.001));
			double design = shownSide.at("/score/goalPoints").asDouble() + shownSide.at("/score/costPoints").asDouble() + shownSide.at("/score/failurePoints").asDouble();
			assertThat(shownSide.at("/total").asDouble()).as("the parts add up").isCloseTo(0.8 * design + 10 * survived, within(0.501));
		}
		assertThat(ann.ok("/ranked/" + ann.match + "/review", null).get("marks").isEmpty()).isFalse();
		ann.refused(path, Map.of("attacks", List.of(hit("SPIKE", null)), "ready", false), 409, "attacks_final");
		assertThat(matches.rating(ann.guest) + matches.rating(ben.guest)).as("the same is at stake for both").isEqualTo(2490);
	}

	@Test
	void whatIsNotChosenInTimeIsDrawnAndTheSameHappensOnce() {
		Pair pair = attacking(false);
		attack(pair.one, false, hit("HOT_KEY", null));
		change("attack_at = attack_at - interval '61 seconds'");
		until(() -> !pair.one.phase().equals("ATTACK"));
		change("quick_at = now() - interval '1 hour'");
		assertThat(pair.one.show().at("/result/opponent/attacked/hits/0/effect").asString()).isEqualTo("HOT_KEY");
		assertThat(pair.one.show().at("/result/opponent/attacked/hits").size()).isEqualTo(2);
		assertThat(pair.other.show().at("/result/opponent/attacked/hits").size()).as("chose nothing").isEqualTo(2);
		assertThat(pair.one.show().get("result")).isEqualTo(pair.one.show().get("result"));
	}

	@Test
	void beingReadyAtTheDeadlineRunsTheAttacksOnce() {
		Pair pair = attacking(false);
		change("attack_at = now() - interval '59900 milliseconds'");
		List<CompletableFuture<Integer>> sent = Stream.of(pair.one, pair.other, pair.one, pair.other)
			.map(player -> CompletableFuture.supplyAsync(() -> player.send("/ranked/" + player.match + "/attack",
					Map.of("attacks", List.of(hit("SPIKE", null), hit("HOT_KEY", null)), "ready", true)).statusCode()))
			.toList();
		assertThat(sent.stream().map(CompletableFuture::join)).allMatch(status -> status == 200 || status == 409);
		until(() -> !pair.one.phase().equals("ATTACK"));
		assertThat(db.sql("select count(distinct attacks) from casual_match where attacked").query(Integer.class).single()).isPositive();
		change("quick_at = now() - interval '1 hour'");
		assertThat(pair.one.show().at("/result/you/total")).isEqualTo(pair.other.show().at("/result/opponent/total"));
	}

	@Test
	void comingBackWhileAttackingKeepsTheChoiceAndStayingAwayLoses() {
		Pair pair = attacking(false);
		attack(pair.one, false, hit("SPIKE", null));
		pair.ones.close();
		until(() -> pair.other.opponent().equals("AWAY"));
		pair.one.attend();
		until(() -> pair.other.opponent().equals("ATTACKING"));
		assertThat(pair.one.show().at("/attack/chosen/0/effect").asString()).isEqualTo("SPIKE");
		pair.others.close();
		until(() -> pair.one.phase().equals("OVER"));
		pair.one.isDecided("WIN", "THEY_LEFT");
		pair.other.isDecided("LOSS", "LEFT");
		assertThat(pair.one.show().at("/result/you/attacked").isNull()).as("no attack ran").isTrue();
		assertThat(pair.one.show().at("/result/you/total")).isEqualTo(pair.one.show().at("/result/you/score/total"));
	}

	@Test
	void theWholeScoreCanBeLevelAndGoToQuickFire() {
		Pair pair = attacking(true);
		attack(pair.one, true, hit("SPIKE", null), hit("SLOW", "database-1"));
		assertThat(attack(pair.other, true, hit("SPIKE", null), hit("SLOW", "database-1")).get("phase").asString()).isEqualTo("QUICK");
		JsonNode quick = pair.one.show().get("quick");
		assertThat(quick.get("score").asInt()).isEqualTo(quick.get("opponentScore").asInt())
			.isEqualTo(db.sql("select max(score) from casual_match where attacked").query(Integer.class).single());
		open(0);
		answer(pair.one, 0, right(pair.one, 0));
		change("quick_at = now() - interval '1 hour'");
		pair.one.isDecided("WIN", "QUICK");
		pair.other.isDecided("LOSS", "QUICK");
	}

	@Test
	void nobodyElseCanSeeOrAttendAMatch() {
		Pair pair = building(casual());
		String[] ids = { pair.one.match, pair.other.match };
		Player stranger = new Player("casual");
		stranger.ok("/casual/join", Map.of());
		for (Player nosy : List.of(pair.one, pair.other, stranger, new Player("casual"))) {
			for (String id : ids) {
				if (!id.equals(nosy.match)) {
					nosy.refused("/casual/" + id, null, 404, "no_match");
					nosy.refused("/casual/" + id + "/submit", good(pair.one), 404, "no_match");
					assertThat(handshake(() -> new Tab(nosy, "/live/casual/" + id))).isEqualTo(404);
				}
			}
		}
		assertThat(handshake(() -> new Tab(pair.one, "/live/casual/" + pair.one.match, "https://elsewhere.example"))).isEqualTo(403);
		assertThat(handshake(() -> new Tab(new Player("ranked"), "/live/ranked"))).isEqualTo(401);
	}

	private static int handshake(Runnable open) {
		try {
			open.run();
			return 101;
		}
		catch (CompletionException refused) {
			return ((WebSocketHandshakeException) refused.getCause()).getResponse().statusCode();
		}
	}

	/** Gives the player a finished Ranked match that ends at this rating. */
	private void reach(Player player, int rating, int arena) {
		db.sql("""
				insert into casual_match (id, guest_id, case_id, seed, build_at, ends_at, tests_left, opponent, opponent_design, opponent_score,
				    opponent_cost, mode, outcome, rating, opponent_rating, rating_change, arena, finished_at)
				values (?, ?, 'ranked-1', 1, now(), now(), 0, 'Mira', '{"nodes":[],"links":[]}', 0, 0, 'RANKED', 'DRAW', 800, 800, ?, ?, now())""")
			.params(UUID.randomUUID(), player.guest, rating - matches.rating(player.guest), arena)
			.update();
	}

	@Test
	void inDifferentArenasTheLowerOneIsPlayedAndEachKeepsTheirOwn() {
		Player low = new Player("ranked").account("low");
		Player high = new Player("ranked").account("high");
		reach(low, 890, 1);
		reach(high, 1060, 3);
		Pair pair = building(together(high, low));
		assertThat(high.show().get("picking").isNull()).isTrue();
		assertThat(high.show().get("arena").asInt()).isEqualTo(1);
		assertThat(caseOf(high).chapter()).isEqualTo(1);
		assertThat(high.show().at("/opponent/name").asString() + high.show().at("/opponent/rating").asInt()).isEqualTo("low890");
		high.submit(poor(high));
		low.submit(good(low));
		pair.one.isDecided("LOSS", "SCORE");
		JsonNode change = high.show().at("/result/rating");
		assertThat(List.of(change.get("before").asInt(), change.get("arenaBefore").asInt(), change.get("arenaAfter").asInt())).containsExactly(1060, 3, 3);
		assertThat(matches.arena(high.guest).number()).isEqualTo(3);
		assertThat(matches.arena(low.guest).number()).isEqualTo(2);
		assertThat(matches.rating(low.guest)).isEqualTo(890 + low.show().at("/result/rating/after").asInt() - 890).isGreaterThan(900);
		assertThat(low.show().at("/result/crate").isNull()).isFalse();
		assertThat(high.ok("/leaderboard/global", null).get("rows").size()).isEqualTo(2);
	}

	@Test
	void playersWhoAreTooFarApartDoNotMeet() {
		Player low = new Player("ranked").account("low");
		Player high = new Player("ranked").account("high");
		reach(high, 1060, 3);
		Tab first = low.search();
		Tab second = high.search();
		low.meet(first);
		high.meet(second);
		assertThat(db.sql("select kind from casual_match where outcome is null").query(String.class).list()).containsExactly("BOT", "BOT");
	}

	@Test
	void aRestartGivesEveryoneTimeToComeBack() {
		Pair pair = casual();
		together.executeWithoutResult(down -> { // this server is not really down, and must not see it in between
			change("gone_at = now() - interval '1 hour'");
			live.goOn();
		});
		assertThat(pair.one.phase()).isEqualTo("READ");
		pair.one.attend();
		pair.other.attend();
		pause(3500);
		assertThat(pair.one.phase()).isEqualTo("READ");
	}
}
