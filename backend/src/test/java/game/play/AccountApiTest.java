package game.play;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;

import game.ScaleRodeoApplication;
import game.engine.Design;
import game.engine.Design.Link;
import game.engine.Design.Node;
import game.problem.Level;
import game.problem.Levels;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Accounts and profiles through a real server and real PostgreSQL. Each browser keeps its own cookies, as a real one does. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class AccountApiTest {

	private static final String PASSWORD = "correct horse";

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private JdbcClient db;

	@Autowired
	private JsonMapper json;

	@Autowired
	private Levels levels;

	private Level level;

	private Object starting;

	private Object better;

	@BeforeEach
	void clean() {
		db.sql("truncate sign_in_try, spring_session_attributes, spring_session, daily_answer, casual_match, attempt, account, guest cascade").update();
		level = levels.find("solo-2").orElseThrow();
		starting = level.startingDesign();
		better = level.referenceDesigns().getLast().design();
	}

	private class Browser {

		private final CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);

		private final HttpClient client = HttpClient.newBuilder().cookieHandler(cookies).build();

		CompletableFuture<HttpResponse<String>> begin(String path, Object body) {
			HttpRequest.Builder request = HttpRequest.newBuilder(address(path));
			if (body != null) {
				request.header("Content-Type", "application/json").POST(BodyPublishers.ofString(json.writeValueAsString(body)));
			}
			return client.sendAsync(request.build(), BodyHandlers.ofString());
		}

		HttpResponse<String> send(String path, Object body) {
			return begin(path, body).join();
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

		void submit(Object design) {
			ok("/api/levels/solo-2/submit", design);
		}

		/** Plays a level and gives back the stars of this one result. */
		int play(String level, Object design) {
			return ok("/api/levels/" + level + "/submit", design).at("/score/stars").asInt();
		}

		/** "xp, player level, cleared, stars, earned badges" from the profile. */
		String profile() {
			JsonNode progress = ok("/api/profile", null).get("progress");
			List<String> earned = new ArrayList<>();
			progress.get("badges").forEach(badge -> {
				if (badge.get("earned").asBoolean()) {
					earned.add(badge.get("id").asString());
				}
			});
			return progress.get("xp").asInt() + " XP, level " + progress.get("level").asInt() + ", " + progress.get("cleared").asInt()
					+ " cleared, " + progress.get("stars").asInt() + " stars, " + earned;
		}

		void signUp(String name) {
			assertThat(ok("/api/account/sign-up", credentials(name, PASSWORD)).get("name").asString()).isEqualTo(name);
		}

		void signIn(String name) {
			ok("/api/account/sign-in", credentials(name, PASSWORD));
		}

		void signOut() {
			ok("/api/account/sign-out", Map.of());
		}

		/** The name of whoever is signed in, or null. */
		String name() {
			JsonNode name = ok("/api/account", null).get("name");
			return name.isNull() ? null : name.asString();
		}

		/** Best score and stars at Level 2, from both places that show them. */
		String progress() {
			JsonNode listed = ok("/api/levels", null).get(1);
			JsonNode shown = ok("/api/levels/solo-2", null);
			assertThat(shown.get("bestScore")).isEqualTo(listed.get("bestScore"));
			assertThat(shown.get("bestStars")).isEqualTo(listed.get("bestStars"));
			return listed.get("bestScore").isNull() ? "none" : listed.get("bestScore").asInt() + "/" + listed.get("bestStars").asInt();
		}

		Optional<String> cookie(String name) {
			return cookies.getCookieStore().getCookies().stream().filter(c -> c.getName().equals(name)).map(HttpCookie::getValue).findFirst();
		}

		void setCookie(String name, String value) {
			HttpCookie cookie = new HttpCookie(name, value);
			cookie.setPath("/");
			cookie.setDomain("localhost.local"); // what the cookie store calls localhost, so the server's own cookie replaces this one
			cookie.setVersion(0);
			cookies.getCookieStore().add(address("/"), cookie);
		}
	}

	private URI address(String path) {
		return URI.create("http://localhost:" + port + path);
	}

	private static Map<String, String> credentials(String name, String password) {
		return Map.of("name", name, "password", password);
	}

	private int count(String table) {
		return db.sql("select count(*) from " + table).query(Integer.class).single();
	}

	/** Every attempt with its owner, so a move, a copy or a change would show. */
	private List<Map<String, Object>> attempts() {
		return db.sql("select id, guest_id, level_id, design::text, score, stars, created_at from attempt order by id").query().listOfRows();
	}

	@Test
	void aGuestKeepsTheirProgressThroughSignUpSignOutAndSignIn() {
		Browser browser = new Browser();
		browser.submit(starting);
		browser.submit(better);
		browser.submit(starting);
		String progress = browser.progress();
		assertThat(progress).endsWith("/3");
		List<Map<String, Object>> before = attempts();

		browser.signUp("Asha_1");
		assertThat(browser.name()).isEqualTo("Asha_1");
		assertThat(browser.progress()).isEqualTo(progress);
		assertThat(browser.cookie("guest")).isEmpty();

		browser.signOut();
		assertThat(browser.name()).isNull();
		assertThat(browser.progress()).isEqualTo("none");

		browser.signIn("asha_1"); // capitals do not matter
		assertThat(browser.name()).isEqualTo("Asha_1");
		assertThat(browser.progress()).isEqualTo(progress);
		assertThat(attempts()).hasSize(3).isEqualTo(before);
		assertThat(count("guest")).isEqualTo(1);

		Browser phone = new Browser();
		phone.signIn("Asha_1");
		assertThat(phone.progress()).isEqualTo(progress);
	}

	@Test
	void aGuestsReviewsMoveIntoTheirAccount() {
		Browser browser = new Browser();
		String first = "/api/levels/solo-2/attempts/" + browser.ok("/api/levels/solo-2/submit", starting).get("attempt").asLong() + "/review";
		String second = "/api/levels/solo-2/attempts/" + browser.ok("/api/levels/solo-2/submit", better).get("attempt").asLong() + "/review";
		JsonNode weak = browser.ok(first, null);
		JsonNode strong = browser.ok(second, null);
		assertThat(weak).isNotEqualTo(strong);

		browser.signUp("asha");
		assertThat(browser.ok(second, null)).isEqualTo(strong);
		assertThat(browser.ok(first, null)).isEqualTo(weak);
		browser.signOut();
		browser.refused(first, null, 404, "no_attempt");

		Browser phone = new Browser();
		phone.signUp("ben");
		phone.refused(first, null, 404, "no_attempt");
		phone.signOut();
		phone.signIn("asha");
		assertThat(phone.ok(first, null)).isEqualTo(weak);
	}

	@Test
	void aCasualMatchAndItsBadgeSurviveSignUp() {
		Browser browser = new Browser();
		String id = browser.ok("/api/casual", Map.of()).get("match").asString();
		browser.signUp("asha");
		assertThat(browser.ok("/api/casual", null).get("open").get("match").asString()).isEqualTo(id);
		assertThat(browser.ok("/api/casual/" + id, null).get("phase").asString()).isEqualTo("READ");
		db.sql("update casual_match set outcome = 'WIN', design = opponent_design, score = 1, cost = 1, finished_at = now()").update();
		assertThat(browser.profile()).isEqualTo("0 XP, level 1, 0 cleared, 0 stars, [first-casual-win]");

		browser.signOut();
		assertThat(browser.send("/api/casual/" + id, null).statusCode()).isEqualTo(404);
		browser.signIn("asha");
		assertThat(browser.profile()).endsWith("[first-casual-win]");
	}

	@Test
	void anAttemptMadeWhileSignedInBelongsToTheAccount() {
		Browser browser = new Browser();
		browser.submit(starting);
		String before = browser.progress();
		browser.signUp("asha");
		browser.submit(better);
		String after = browser.progress();
		assertThat(after).isNotEqualTo(before).endsWith("/3");
		assertThat(browser.cookie("guest")).isEmpty();
		browser.signOut();
		browser.signIn("asha");
		assertThat(browser.progress()).isEqualTo(after);
		assertThat(count("attempt")).isEqualTo(2);
		assertThat(count("guest")).isEqualTo(1);
	}

	@Test
	void signingUpBeforePlayingStartsEmpty() {
		Browser browser = new Browser();
		browser.signUp("asha");
		assertThat(browser.progress()).isEqualTo("none");
		browser.submit(better);
		assertThat(browser.progress()).endsWith("/3");
		browser.signOut();
		browser.signIn("asha");
		assertThat(browser.progress()).endsWith("/3");
	}

	@Test
	void aFailedSignUpChangesNothingAndCanBeTriedAgain() {
		Browser other = new Browser();
		other.signUp("Taken");
		int guests = count("guest");
		new Browser().refused("/api/account/sign-up", credentials("tAKEN", PASSWORD), 409, "name_taken");
		assertThat(count("guest")).as("no guest left over").isEqualTo(guests);

		Browser browser = new Browser();
		browser.submit(better);
		String progress = browser.progress();
		browser.refused("/api/account/sign-up", credentials("taken", PASSWORD), 409, "name_taken");
		for (String name : new String[] { "", "ab", "a".repeat(21), "has space", "<b>hi</b>", "naïve" }) {
			browser.refused("/api/account/sign-up", credentials(name, PASSWORD), 422, "bad_name");
		}
		browser.refused("/api/account/sign-up", credentials("asha", "1234567"), 422, "bad_password");
		browser.refused("/api/account/sign-up", credentials("asha", "é".repeat(37)), 422, "bad_password");
		browser.refused("/api/account/sign-up", Map.of("name", "asha"), 422, "bad_password");
		browser.refused("/api/account/sign-up", Map.of("name", "asha", "password", PASSWORD, "guestId", "x"), 400, "malformed");
		assertThat(browser.name()).isNull();
		assertThat(browser.progress()).isEqualTo(progress);
		assertThat(count("account")).isEqualTo(1);

		browser.signUp("asha");
		assertThat(browser.progress()).isEqualTo(progress);
	}

	@Test
	void repeatingASignUpClaimsNothingTwice() {
		Browser browser = new Browser();
		browser.submit(better);
		String progress = browser.progress();
		String guest = browser.cookie("guest").orElseThrow();
		browser.signUp("asha");
		browser.refused("/api/account/sign-up", credentials("asha", PASSWORD), 409, "signed_in");
		browser.refused("/api/account/sign-up", credentials("asha2", PASSWORD), 409, "signed_in");

		// The first answer never arrived, so this browser still has only the old guest cookie.
		Browser retry = new Browser();
		retry.setCookie("guest", guest);
		retry.refused("/api/account/sign-up", credentials("asha", PASSWORD), 409, "name_taken");
		retry.signIn("asha");
		assertThat(retry.progress()).isEqualTo(progress);

		Browser thief = new Browser();
		thief.setCookie("guest", guest);
		thief.signUp("someone_else");
		assertThat(thief.progress()).isEqualTo("none");
		assertThat(count("attempt")).isEqualTo(1);
		assertThat(browser.progress()).isEqualTo(progress);
	}

	@Test
	void onlyOneOfManySignUpsAtOnceGetsTheProgress() {
		for (int round = 0; round < 3; round++) {
			clean();
			Browser browser = new Browser();
			browser.submit(better);
			String progress = browser.progress();
			String guest = browser.cookie("guest").orElseThrow();
			List<Browser> tabs = new ArrayList<>();
			List<CompletableFuture<HttpResponse<String>>> answers = new ArrayList<>();
			for (int i = 0; i < 6; i++) {
				Browser tab = new Browser();
				tab.setCookie("guest", guest);
				tabs.add(tab);
			}
			for (int i = 0; i < 6; i++) {
				answers.add(tabs.get(i).begin("/api/account/sign-up", credentials("tab_" + i, PASSWORD)));
			}
			int owners = 0;
			for (int i = 0; i < 6; i++) {
				int status = answers.get(i).join().statusCode();
				// Late ones see that the guest is gone and start empty. Simultaneous ones are refused.
				assertThat(status).isIn(200, 409);
				if (status == 200 && tabs.get(i).progress().equals(progress)) {
					owners++;
				}
			}
			assertThat(owners).isEqualTo(1);
			assertThat(count("attempt")).isEqualTo(1);
		}
	}

	@Test
	void theDatabaseLetsAGuestBeClaimedOnlyOnce(@Autowired Accounts accounts, @Autowired Attempts store) {
		Optional<UUID> guest = Optional.of(store.newGuest());
		List<CompletableFuture<Boolean>> claims = new ArrayList<>();
		for (int i = 0; i < 8; i++) {
			String name = "claim_" + i;
			claims.add(CompletableFuture.supplyAsync(() -> {
				try {
					accounts.create(name, "hash", guest);
					return true;
				}
				catch (Accounts.AlreadyClaimed lost) {
					return false;
				}
			}));
		}
		assertThat(claims.stream().filter(CompletableFuture::join).count()).isEqualTo(1);
		assertThat(count("account")).isEqualTo(1);
		assertThat(count("guest")).isEqualTo(1);
	}

	@Test
	void twoPeopleOnOneBrowserNeverSeeEachOthersProgress() {
		Browser browser = new Browser();
		browser.submit(better);
		String first = browser.progress();
		String firstGuest = browser.cookie("guest").orElseThrow();
		browser.signUp("first");
		String firstSession = browser.cookie("session").orElseThrow();
		browser.signOut();

		// Neither the old session nor the old guest cookie opens the account again.
		Browser old = new Browser();
		old.setCookie("session", firstSession);
		old.setCookie("guest", firstGuest);
		assertThat(old.name()).isNull();
		assertThat(old.progress()).isEqualTo("none");
		old.submit(starting);
		assertThat(old.cookie("guest").orElseThrow()).isNotEqualTo(firstGuest);
		assertThat(db.sql("select count(*) from attempt where guest_id = ?::uuid").param(firstGuest).query(Integer.class).single()).isEqualTo(1);

		browser.submit(starting);
		String second = browser.progress();
		assertThat(second).isNotEqualTo(first);
		browser.signUp("second");
		assertThat(browser.progress()).isEqualTo(second);

		// Switching without signing out first gives a new session too.
		String secondSession = browser.cookie("session").orElseThrow();
		browser.signIn("first");
		assertThat(browser.cookie("session").orElseThrow()).isNotEqualTo(secondSession);
		assertThat(browser.progress()).isEqualTo(first);
		browser.signOut();
		assertThat(browser.progress()).isEqualTo("none");
		browser.signIn("second");
		assertThat(browser.progress()).isEqualTo(second);
	}

	@Test
	void signingInLeavesGuestProgressWithTheGuest() {
		Browser browser = new Browser();
		browser.signUp("asha");
		browser.signOut();
		browser.submit(better);
		String guest = browser.progress();
		browser.signIn("asha");
		assertThat(browser.progress()).isEqualTo("none");
		browser.signOut();
		assertThat(browser.progress()).isEqualTo(guest);
	}

	/** Level 5 with two replicas and this many caches: 1 earns 3 stars, 2 cost too much and earn 2. */
	private static Design levelFive(int caches) {
		List<Node> nodes = new ArrayList<>(List.of(new Node("app-server-1", "app-server"), new Node("database-1", "database"),
				new Node("read-replica-1", "read-replica"), new Node("read-replica-2", "read-replica")));
		List<Link> links = new ArrayList<>(List.of(new Link("users", "app-server-1"), new Link("app-server-1", "database-1"),
				new Link("app-server-1", "read-replica-1"), new Link("app-server-1", "read-replica-2"),
				new Link("database-1", "read-replica-1"), new Link("database-1", "read-replica-2")));
		for (int i = 1; i <= caches; i++) {
			nodes.add(new Node("cache-" + i, "cache"));
			links.add(new Link("app-server-1", "cache-" + i));
		}
		return new Design(nodes, links);
	}

	@Test
	void whatAGuestPlayedCountsAsSoonAsTheySignUp() {
		Browser browser = new Browser();
		assertThat(browser.play("solo-5", levelFive(2))).isEqualTo(2);
		assertThat(browser.play("solo-2", starting)).isZero();
		browser.refused("/api/profile", null, 401, "signed_out");

		browser.signUp("asha");
		assertThat(browser.ok("/api/profile", null).get("name").asString()).isEqualTo("asha");
		assertThat(browser.profile()).isEqualTo("20 XP, level 1, 1 cleared, 2 stars, [first-clear]");
		browser.signOut();
		browser.refused("/api/profile", null, 401, "signed_out");
		browser.signIn("asha");
		assertThat(browser.profile()).isEqualTo("20 XP, level 1, 1 cleared, 2 stars, [first-clear]");
	}

	@Test
	void onlyANewStarEarnsMoreXp() {
		Browser browser = new Browser();
		browser.signUp("asha");
		String empty = "0 XP, level 1, 0 cleared, 0 stars, []";
		assertThat(browser.profile()).isEqualTo(empty);
		assertThat(browser.play("solo-5", levels.find("solo-5").orElseThrow().startingDesign())).isZero();
		assertThat(browser.profile()).isEqualTo(empty);

		String two = "20 XP, level 1, 1 cleared, 2 stars, [first-clear]";
		browser.play("solo-5", levelFive(2));
		assertThat(browser.profile()).isEqualTo(two);
		browser.play("solo-5", levelFive(2));
		browser.play("solo-5", levels.find("solo-5").orElseThrow().startingDesign());
		assertThat(browser.profile()).as("the same stars, then fewer").isEqualTo(two);

		String three = "30 XP, level 1, 1 cleared, 3 stars, [first-clear, three-stars]";
		assertThat(browser.play("solo-5", levelFive(1))).isEqualTo(3);
		assertThat(browser.profile()).as("one star more").isEqualTo(three);
		browser.play("solo-5", levelFive(1));
		browser.play("solo-5", levelFive(2));
		assertThat(browser.profile()).isEqualTo(three);
		assertThat(count("attempt")).isEqualTo(7);
	}

	@Test
	void practiceAndSimulationEarnNothing() {
		Browser browser = new Browser();
		browser.signUp("asha");
		browser.ok("/api/levels/solo-5/test", levelFive(1));
		browser.ok("/api/simulate", Map.of("design", levelFive(1), "traffic", Map.of("READ", 100), "events", List.of()));
		assertThat(browser.profile()).isEqualTo("0 XP, level 1, 0 cleared, 0 stars, []");
	}

	@Test
	void clearingAllOfChapterOneEarnsItsBadgeOnce() {
		Browser browser = new Browser();
		browser.signUp("asha");
		for (int number = 1; number <= 4; number++) {
			String id = "solo-" + number;
			assertThat(browser.play(id, levels.find(id).orElseThrow().referenceDesigns().getFirst().design())).isEqualTo(3);
		}
		assertThat(browser.profile()).isEqualTo("120 XP, level 3, 4 cleared, 12 stars, [first-clear, three-stars]");
		browser.play("solo-5", levelFive(2));
		String all = "140 XP, level 3, 5 cleared, 14 stars, [first-clear, three-stars, chapter-1]";
		assertThat(browser.profile()).isEqualTo(all);
		browser.play("solo-1", levels.find("solo-1").orElseThrow().referenceDesigns().getFirst().design());
		assertThat(browser.profile()).isEqualTo(all);
	}

	@Test
	void laterChaptersCountForAnAccountButNotForTheChapterOneBadge() {
		Browser browser = new Browser();
		browser.signUp("asha");
		int xp = 0;
		int cleared = 0;
		for (Level each : levels.all().stream().filter(Level::needsAccount).toList()) {
			assertThat(browser.play(each.id(), each.startingDesign())).as(each.id()).isZero();
			assertThat(browser.play(each.id(), each.referenceDesigns().getFirst().design())).as(each.id()).isEqualTo(3);
			browser.play(each.id(), each.referenceDesigns().getLast().design());
			xp += 30;
			cleared++;
			assertThat(browser.profile()).startsWith(xp + " XP, level " + (1 + xp / 50) + ", " + cleared + " cleared, ");
		}
		assertThat(browser.profile()).isEqualTo("600 XP, level 13, 20 cleared, 60 stars, [first-clear, three-stars]");
		JsonNode progress = browser.ok("/api/profile", null).get("progress");
		assertThat(progress.get("levels").asInt()).isEqualTo(25);
		assertThat(progress.get("mostStars").asInt()).isEqualTo(75);

		Browser other = new Browser();
		other.signUp("other");
		assertThat(other.profile()).startsWith("0 XP");
		assertThat(other.ok("/api/levels/solo-7", null).get("bestScore").isNull()).isTrue();
	}

	@Test
	void signingOutLocksWhatWasOpen() {
		Browser browser = new Browser();
		Level seven = levels.find("solo-7").orElseThrow();
		Object run = Map.of("design", levelFive(1), "traffic", Map.of("READ", 100), "events", List.of());
		browser.signUp("asha");
		browser.ok("/api/levels/solo-7", null);
		browser.ok("/api/simulate", run);
		browser.play("solo-7", seven.startingDesign());
		int attempts = count("attempt");
		int guests = count("guest");

		browser.signOut();
		browser.refused("/api/levels/solo-7", null, 401, "sign_in");
		browser.refused("/api/levels/solo-7/test", seven.startingDesign(), 401, "sign_in");
		browser.refused("/api/levels/solo-7/submit", seven.startingDesign(), 401, "sign_in");
		browser.refused("/api/simulate", null, 401, "sign_in");
		browser.refused("/api/simulate", run, 401, "sign_in");
		assertThat(count("attempt")).isEqualTo(attempts);
		assertThat(count("guest")).as("and nobody became a guest by trying").isEqualTo(guests);

		browser.signIn("asha");
		assertThat(browser.ok("/api/levels/solo-7", null).get("bestScore").asInt()).isEqualTo(1);
	}

	@Test
	void aProfileShowsOnlyItsOwnersProgress() {
		Browser first = new Browser();
		first.signUp("first");
		first.play("solo-5", levelFive(1));
		String own = first.profile();

		Browser second = new Browser();
		second.signUp("second");
		assertThat(second.profile()).startsWith("0 XP").endsWith("[]");
		for (String attempt : List.of("?name=first", "?guestId=" + db.sql("select guest_id::text from account where name = 'first'").query(String.class).single())) {
			JsonNode answer = second.ok("/api/profile" + attempt, null);
			assertThat(answer.get("name").asString()).isEqualTo("second");
			assertThat(answer.at("/progress/xp").asInt()).isZero();
		}
		assertThat(second.send("/api/profile/first", null).statusCode()).isEqualTo(404);
		second.play("solo-5", levelFive(2));
		assertThat(second.profile()).startsWith("20 XP");
		assertThat(first.profile()).isEqualTo(own);

		// The same browser, one person after the other.
		first.signOut();
		first.signIn("second");
		assertThat(first.profile()).isEqualTo(second.profile()).isNotEqualTo(own);
	}

	@Test
	void aWrongNameAndAWrongPasswordGetTheSameAnswer() {
		Browser browser = new Browser();
		browser.signUp("asha");
		browser.signOut();
		HttpResponse<String> wrongPassword = browser.send("/api/account/sign-in", credentials("asha", "not the one"));
		HttpResponse<String> wrongName = browser.send("/api/account/sign-in", credentials("nobody", PASSWORD));
		assertThat(wrongPassword.statusCode()).isEqualTo(401);
		assertThat(wrongName.statusCode()).isEqualTo(401);
		assertThat(wrongPassword.body()).isEqualTo(wrongName.body());
		browser.refused("/api/account/sign-in", Map.of(), 401, "wrong_password");
		assertThat(browser.name()).isNull();
	}

	@Test
	void passwordsAreHashedAndNeverSentBack() {
		Browser browser = new Browser();
		HttpResponse<String> answer = browser.send("/api/account/sign-up", credentials("asha", PASSWORD));
		assertThat(json.readTree(answer.body()).propertyNames()).containsExactly("name");
		assertThat(db.sql("select password from account").query(String.class).single()).startsWith("{bcrypt}").doesNotContain(PASSWORD);
	}

	@Test
	void guestsGetNoSessionAndAFormOnAnotherSiteCannotPost() throws Exception {
		Browser guest = new Browser();
		guest.submit(starting);
		assertThat(guest.name()).isNull();
		assertThat(guest.cookie("session")).isEmpty();
		assertThat(guest.cookie("JSESSIONID")).isEmpty();

		for (String path : List.of("/api/account/sign-up", "/api/account/sign-in", "/api/account/sign-out", "/api/levels/solo-2/submit")) {
			for (String type : List.of("text/plain", "application/x-www-form-urlencoded", "multipart/form-data; boundary=x")) {
				HttpRequest request = HttpRequest.newBuilder(address(path))
					.header("Content-Type", type)
					.POST(BodyPublishers.ofString(json.writeValueAsString(credentials("asha", PASSWORD))))
					.build();
				assertThat(guest.client.send(request, BodyHandlers.ofString()).statusCode()).as(path + " " + type).isEqualTo(415);
			}
		}
		assertThat(count("account")).isZero();
	}

	/** What the session table holds, as "name=text", with everything that can be read in the saved bytes. */
	private List<String> savedInSessions() {
		return db.sql("select attribute_name, attribute_bytes from spring_session_attributes order by attribute_name")
			.query((row, number) -> row.getString(1) + "=" + new String(row.getBytes(2), StandardCharsets.ISO_8859_1))
			.list();
	}

	@Test
	void aSessionHoldsOnlyTheGuestIdAndTheName() {
		Browser browser = new Browser();
		browser.signUp("asha");
		String guestId = db.sql("select guest_id::text from account").query(String.class).single();
		String hash = db.sql("select password from account").query(String.class).single();

		for (String after : List.of("sign-up", "sign-in")) {
			List<String> saved = savedInSessions();
			assertThat(saved).as(after).hasSize(2);
			assertThat(saved.get(0)).startsWith("guestId=").endsWith(guestId);
			assertThat(saved.get(1)).startsWith("name=").endsWith("asha");
			assertThat(String.join("", saved)).doesNotContain(PASSWORD, hash, hash.substring(8), "bcrypt", "$2a$");
			assertThat(db.sql("select max_inactive_interval from spring_session").query(Integer.class).single()).isEqualTo(30 * 24 * 60 * 60);
			browser.signOut();
			assertThat(count("spring_session")).as("gone from the database").isZero();
			browser.signIn("asha");
		}
	}

	@Test
	void aSignInOutlivesTheServerItWasMadeOn() {
		Browser browser = new Browser();
		browser.submit(better);
		browser.signUp("asha");
		String progress = browser.progress();
		String session = browser.cookie("session").orElseThrow();
		int first = port;
		try (ConfigurableApplicationContext next = new SpringApplicationBuilder(ScaleRodeoApplication.class).run("--server.port=0")) {
			port = next.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
			assertThat(port).isNotEqualTo(first);
			assertThat(browser.name()).isEqualTo("asha");
			assertThat(browser.progress()).isEqualTo(progress);
			browser.signOut();
		}
		finally {
			port = first;
		}
		Browser old = new Browser();
		old.setCookie("session", session);
		assertThat(old.name()).as("signed out everywhere").isNull();
	}

	@Test
	void theSessionCookieIsSecureOnlyBehindHttps() throws Exception {
		new Browser().signUp("asha");
		for (boolean https : List.of(false, true)) {
			HttpRequest request = HttpRequest.newBuilder(address("/api/account/sign-in"))
				.header("Content-Type", "application/json")
				.header("X-Forwarded-Proto", https ? "https" : "http")
				.POST(BodyPublishers.ofString(json.writeValueAsString(credentials("asha", PASSWORD))))
				.build();
			List<String> cookies = new Browser().client.send(request, BodyHandlers.ofString()).headers().allValues("Set-Cookie");
			assertThat(cookies).hasSize(1);
			assertThat(cookies.getFirst()).startsWith("session=").contains("Max-Age=2592000", "Path=/", "HttpOnly", "SameSite=Lax");
			assertThat(cookies.getFirst().contains("Secure")).isEqualTo(https);
		}
	}

	private void wrongPassword(String name) {
		new Browser().refused("/api/account/sign-in", credentials(name, "not the one"), 401, "wrong_password");
	}

	private String endOfWait() {
		return db.sql("select ends_at::text from sign_in_try").query(String.class).single();
	}

	@Test
	void fiveWrongPasswordsMakeANameWaitForAMinute() {
		Browser signedIn = new Browser();
		signedIn.signUp("asha");
		new Browser().signUp("other");
		for (String name : List.of("asha", "ASHA", "Asha", "aSHa", "ashA")) {
			wrongPassword(name);
		}
		String end = endOfWait();
		for (String name : List.of("asha", "AsHa")) {
			for (String password : List.of("not the one", PASSWORD)) {
				HttpResponse<String> answer = new Browser().send("/api/account/sign-in", credentials(name, password));
				assertThat(answer.statusCode()).isEqualTo(429);
				long wait = Long.parseLong(answer.headers().firstValue("Retry-After").orElseThrow());
				assertThat(wait).isBetween(1L, SignInTries.WAIT.toSeconds());
				assertThat(answer.body()).contains("Too many wrong tries for this name. You can try again in " + wait + " second");
			}
		}
		assertThat(endOfWait()).as("trying again does not make it longer").isEqualTo(end);

		assertThat(signedIn.name()).as("whoever is signed in already stays so").isEqualTo("asha");
		new Browser().signIn("other");

		db.sql("update sign_in_try set ends_at = now()").update();
		for (int i = 1; i < SignInTries.MOST; i++) {
			wrongPassword("asha");
		}
		new Browser().signIn("asha");
		assertThat(count("sign_in_try")).as("the right password clears it").isZero();
	}

	@Test
	void aNameWithoutAnAccountHasToWaitJustTheSame() {
		for (int i = 0; i < SignInTries.MOST; i++) {
			wrongPassword("nobody");
		}
		new Browser().refused("/api/account/sign-in", credentials("nobody", PASSWORD), 429, "wait");
		wrongPassword("n".repeat(5000));
		wrongPassword("\u212Aim"); // PostgreSQL may turn this sign into a k
		assertThat(count("sign_in_try")).as("only what could be a name is kept").isEqualTo(1);
	}

	@Test
	void manyGuessesAtOnceGetNoMoreThanFive() {
		new Browser().signUp("asha");
		for (int round = 0; round < 3; round++) {
			List<CompletableFuture<HttpResponse<String>>> answers = new ArrayList<>();
			for (int i = 0; i < 20; i++) {
				answers.add(new Browser().begin("/api/account/sign-in", credentials(i % 2 == 0 ? "asha" : "ASHA", "not the one")));
			}
			List<Integer> statuses = answers.stream().map(answer -> answer.join().statusCode()).toList();
			assertThat(statuses).containsOnly(401, 429).filteredOn(status -> status == 401).hasSize(SignInTries.MOST);
			db.sql("update sign_in_try set ends_at = now()").update();
		}
	}
}
