package game.play;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

import game.engine.Components;
import game.engine.Engine;
import game.problem.DailyBugs;
import jakarta.servlet.http.Cookie;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** Daily Bug with real requests against real PostgreSQL, on a clock the test can move. */
@SpringBootTest
@AutoConfigureMockMvc
class DailyApiTest {

	private static final LocalDate MONDAY = LocalDate.of(2026, 12, 28);

	private static final String FOURTH = "only-in-this-test";

	/** Starts at noon and keeps time in UTC, like the real one. */
	static class MovableClock extends Clock {

		private volatile Instant now;

		void set(String instant) {
			now = Instant.parse(instant);
		}

		void noonOn(LocalDate day) {
			set(day + "T12:00:00Z");
		}

		@Override
		public Instant instant() {
			return now;
		}

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return Clock.fixed(now, zone);
		}
	}

	/** The puzzles of the app, until a test adds one more as a redeploy would. */
	static class RedeployedBugs extends DailyBugs {

		private final DailyBugs four;

		private volatile boolean redeployed;

		RedeployedBugs(JsonMapper json, Components components, Engine engine, Resource[] files, Resource[] andOneMore) throws IOException {
			super(json, components, engine, files);
			four = new DailyBugs(json, components, engine, andOneMore);
		}

		@Override
		public List<DailyBug> all() {
			return redeployed ? four.all() : super.all();
		}

		@Override
		public DailyBug turn(LocalDate day) {
			return redeployed ? four.turn(day) : super.turn(day);
		}

		@Override
		public Optional<DailyBug> find(String id) {
			return redeployed ? four.find(id) : super.find(id);
		}
	}

	@TestConfiguration
	static class Setup {

		/** The fourth puzzle is the first one under another name. It exists only here. */
		@Bean
		@Primary
		RedeployedBugs redeployed(JsonMapper json, Components components, Engine engine,
				@Value("classpath:problems/daily/*.json") Resource[] files) throws IOException {
			ObjectNode fourth = (ObjectNode) json.readTree(files[0].getContentAsByteArray());
			((ObjectNode) fourth.get("problem")).put("id", FOURTH).put("number", 4);
			Resource[] andOneMore = Arrays.copyOf(files, files.length + 1);
			andOneMore[files.length] = new ByteArrayResource(json.writeValueAsBytes(fourth));
			return new RedeployedBugs(json, components, engine, files, andOneMore);
		}

		@Bean
		@Primary
		MovableClock movable() {
			return new MovableClock();
		}
	}

	@Autowired
	private MockMvc web;

	@Autowired
	private JdbcClient db;

	@Autowired
	private JsonMapper json;

	@Autowired
	private RedeployedBugs bugs;

	@Autowired
	private MovableClock clock;

	private Cookie[] player;

	@BeforeEach
	void clean() throws Exception {
		db.sql("truncate daily_puzzle, daily_answer, casual_match, attempt, account, guest cascade").update();
		bugs.redeployed = false;
		clock.noonOn(MONDAY);
		player = signUp("first");
	}

	private Cookie[] signUp(String name) throws Exception {
		return web.perform(post("/api/account/sign-up").contentType(MediaType.APPLICATION_JSON)
			.content(json.writeValueAsString(Map.of("name", name, "password", "long enough")))).andReturn().getResponse().getCookies();
	}

	private MockHttpServletResponse send(Cookie[] as, LocalDate day, int option) throws Exception {
		return send(as, Map.of("day", day.toString(), "puzzle", bugs.turn(day).problem().id(), "option", option));
	}

	private MockHttpServletResponse send(Cookie[] as, Map<String, Object> answer) throws Exception {
		var request = post("/api/daily").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(answer));
		return web.perform(as == null ? request : request.cookie(as)).andReturn().getResponse();
	}

	private JsonNode ok(MockHttpServletResponse response) throws Exception {
		assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
		return json.readTree(response.getContentAsString());
	}

	private void refused(MockHttpServletResponse response, int status, String code) throws Exception {
		assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(status);
		assertThat(json.readTree(response.getContentAsString()).at("/issues/0/code").asString()).isEqualTo(code);
	}

	private JsonNode show(Cookie[] as) throws Exception {
		return ok(web.perform(get("/api/daily").cookie(as)).andReturn().getResponse());
	}

	private int best(LocalDate day) {
		return bugs.turn(day).best();
	}

	private int wrong(LocalDate day) {
		return (best(day) + 1) % 3;
	}

	/** Goes to noon on this day and answers. */
	private int streakAfter(LocalDate day, boolean right) throws Exception {
		clock.noonOn(day);
		return ok(send(player, day, right ? best(day) : wrong(day))).get("streak").asInt();
	}

	private int rows() {
		return db.sql("select count(*) from daily_answer").query(Integer.class).single();
	}

	@Test
	void aGuestCanNeitherSeeNorAnswerIt() throws Exception {
		refused(web.perform(get("/api/daily")).andReturn().getResponse(), 401, "sign_in");
		refused(send(null, MONDAY, 0), 401, "sign_in");
		assertThat(rows()).isZero();
	}

	@Test
	void everyoneGetsTheSamePuzzleOnTheSameDayAndAnotherTheNext() throws Exception {
		JsonNode mine = show(player);
		assertThat(show(signUp("second"))).isEqualTo(mine);
		assertThat(mine.get("day").asString()).isEqualTo("2026-12-28");
		clock.noonOn(MONDAY.plusDays(1));
		assertThat(show(player).at("/problem/id")).isNotEqualTo(mine.at("/problem/id"));
	}

	@Test
	void nothingThatGivesTheAnswerAwayIsSentBefore() throws Exception {
		for (LocalDate day = MONDAY; day.isBefore(MONDAY.plusDays(3)); day = day.plusDays(1)) {
			clock.noonOn(day);
			String body = web.perform(get("/api/daily").cookie(player)).andReturn().getResponse().getContentAsString();
			assertThat(json.readTree(body).get("outcome").isNull()).isTrue();
			assertThat(body).doesNotContain("lesson", "simplified", "source", "referenceDesigns", "failures", "seed", "best\"", "scores",
					bugs.turn(day).problem().lesson().substring(0, 30));
			JsonNode answered = ok(send(player, day, wrong(day))).get("outcome");
			assertThat(answered.get("lesson").asString()).isEqualTo(bugs.turn(day).problem().lesson());
			assertThat(answered.get("best").asInt()).isEqualTo(best(day));
			assertThat(answered.at("/fixed/overall/goalMet").asBoolean()).isTrue();
		}
	}

	@Test
	void aWrongAnswerUsesTheTry() throws Exception {
		JsonNode answered = ok(send(player, MONDAY, wrong(MONDAY)));
		assertThat(answered.at("/outcome/solved").asBoolean()).isFalse();
		assertThat(answered.get("streak").asInt()).isZero();
		refused(send(player, MONDAY, best(MONDAY)), 409, "answered");
		assertThat(show(player)).isEqualTo(answered);
		assertThat(rows()).isEqualTo(1);
	}

	@Test
	void aPickThatDoesNotExistCostsNothing() throws Exception {
		refused(send(player, MONDAY, 3), 422, "bad_option");
		refused(send(player, MONDAY, -1), 422, "bad_option");
		assertThat(rows()).isZero();
		assertThat(ok(send(player, MONDAY, best(MONDAY))).at("/outcome/solved").asBoolean()).isTrue();
	}

	@Test
	void eightAnswersAtOnceAreOne() throws Exception {
		List<Callable<Integer>> all = new ArrayList<>();
		for (int i = 0; i < 8; i++) {
			int option = i % 3;
			all.add(() -> send(player, MONDAY, option).getStatus());
		}
		List<Integer> statuses = new ArrayList<>();
		try (ExecutorService threads = Executors.newFixedThreadPool(8)) {
			for (Future<Integer> each : threads.invokeAll(all)) {
				statuses.add(each.get());
			}
		}
		assertThat(statuses).containsOnly(200, 409).filteredOn(status -> status == 200).hasSize(1);
		assertThat(rows()).isEqualTo(1);
	}

	@Test
	void solvedDaysInARowMakeAStreak() throws Exception {
		assertThat(streakAfter(MONDAY, true)).isEqualTo(1);
		assertThat(streakAfter(MONDAY.plusDays(1), true)).isEqualTo(2);
		assertThat(streakAfter(MONDAY.plusDays(2), true)).isEqualTo(3);
		clock.noonOn(MONDAY.plusDays(3));
		assertThat(show(player).get("streak").asInt()).as("still time to go on").isEqualTo(3);
	}

	@Test
	void aMissedDayStartsAgain() throws Exception {
		streakAfter(MONDAY, true);
		streakAfter(MONDAY.plusDays(1), true);
		clock.noonOn(MONDAY.plusDays(3));
		assertThat(show(player).get("streak").asInt()).isZero();
		assertThat(streakAfter(MONDAY.plusDays(3), true)).isEqualTo(1);
	}

	@Test
	void aWrongDayStartsAgain() throws Exception {
		streakAfter(MONDAY, true);
		assertThat(streakAfter(MONDAY.plusDays(1), false)).isZero();
		assertThat(streakAfter(MONDAY.plusDays(2), true)).isEqualTo(1);
	}

	@Test
	void midnightInUtcEndsTheDay() throws Exception {
		clock.set("2026-12-28T23:59:59.999Z");
		assertThat(ok(send(player, MONDAY, best(MONDAY))).get("streak").asInt()).isEqualTo(1);
		clock.set("2026-12-29T00:00:00Z");
		JsonNode next = show(player);
		assertThat(next.get("day").asString()).isEqualTo("2026-12-29");
		assertThat(next.get("outcome").isNull()).isTrue();
		assertThat(next.get("streak").asInt()).isEqualTo(1);
	}

	@Test
	void anOldTabAfterMidnightDoesNotUseTodaysTry() throws Exception {
		clock.set("2026-12-29T00:00:01Z");
		refused(send(player, MONDAY, best(MONDAY)), 409, "new_day");
		refused(send(player, MONDAY.plusDays(2), 0), 409, "new_day");
		assertThat(rows()).isZero();
		LocalDate today = MONDAY.plusDays(1);
		assertThat(ok(send(player, today, best(today))).at("/outcome/solved").asBoolean()).isTrue();
	}

	@Test
	void aFourthPuzzleAddedDuringTheDayWaitsForItsTurn() throws Exception {
		streakAfter(MONDAY.minusDays(1), true);
		clock.noonOn(MONDAY);
		JsonNode before = show(player);
		String puzzle = before.at("/problem/id").asString();
		int right = best(MONDAY);

		bugs.redeployed = true;
		assertThat(bugs.turn(MONDAY).problem().id()).as("whose turn it would be now").isEqualTo(FOURTH);
		assertThat(show(player)).isEqualTo(before);
		Cookie[] second = signUp("second");
		assertThat(show(second).at("/problem/id").asString()).isEqualTo(puzzle);

		refused(send(player, Map.of("day", "2026-12-28", "puzzle", FOURTH, "option", right)), 409, "other_puzzle");
		refused(send(player, Map.of("day", "2026-12-28", "option", right)), 409, "other_puzzle");
		assertThat(rows()).as("only yesterday's").isEqualTo(1);
		assertThat(show(player)).as("the try is still there").isEqualTo(before);

		JsonNode answered = ok(send(player, Map.of("day", "2026-12-28", "puzzle", puzzle, "option", right)));
		assertThat(answered.at("/problem/id").asString()).isEqualTo(puzzle);
		assertThat(answered.at("/outcome/solved").asBoolean()).isTrue();
		assertThat(answered.get("streak").asInt()).isEqualTo(2);
		assertThat(show(player)).isEqualTo(answered);
		assertThat(show(second).at("/problem/id").asString()).isEqualTo(puzzle);

		clock.noonOn(LocalDate.of(2027, 1, 1));
		assertThat(show(player).at("/problem/id").asString()).as("its own turn").isEqualTo(FOURTH);
	}

	/** Answers saved before the puzzle of a day was. */
	@Test
	void aDayThatWasAnsweredBeforeKeepsThatPuzzleAndTheStreak() throws Exception {
		streakAfter(MONDAY.minusDays(1), true);
		streakAfter(MONDAY, true);
		JsonNode answered = show(player);
		db.sql("truncate daily_puzzle cascade").update();

		bugs.redeployed = true;
		assertThat(show(player)).isEqualTo(answered);
		assertThat(answered.get("streak").asInt()).isEqualTo(2);
		assertThat(show(signUp("second")).at("/problem/id")).isEqualTo(answered.at("/problem/id"));
	}

	@Test
	void accountsDoNotShareTriesAndNoXpIsEarned() throws Exception {
		Cookie[] other = signUp("second");
		ok(send(player, MONDAY, best(MONDAY)));
		assertThat(show(other).get("outcome").isNull()).isTrue();
		assertThat(ok(send(other, MONDAY, wrong(MONDAY))).get("streak").asInt()).isZero();
		assertThat(show(player).get("streak").asInt()).isEqualTo(1);
		JsonNode profile = ok(web.perform(get("/api/profile").cookie(player)).andReturn().getResponse());
		assertThat(profile.at("/progress/xp").asInt()).isZero();
	}
}
