package game.play;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

import game.problem.DailyBugs;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Daily Bug with real requests against real PostgreSQL, on a clock the test can move. */
@SpringBootTest
@AutoConfigureMockMvc
class DailyApiTest {

	private static final LocalDate MONDAY = LocalDate.of(2026, 12, 28);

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

	@TestConfiguration
	static class Time {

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
	private DailyBugs bugs;

	@Autowired
	private MovableClock clock;

	private MockHttpSession player;

	@BeforeEach
	void clean() throws Exception {
		db.sql("truncate daily_answer, casual_match, attempt, account, guest").update();
		clock.noonOn(MONDAY);
		player = signUp("first");
	}

	private MockHttpSession signUp(String name) throws Exception {
		return (MockHttpSession) web.perform(post("/api/account/sign-up").contentType(MediaType.APPLICATION_JSON)
			.content(json.writeValueAsString(Map.of("name", name, "password", "long enough")))).andReturn().getRequest().getSession();
	}

	private MockHttpServletResponse send(MockHttpSession as, LocalDate day, int option) throws Exception {
		var request = post("/api/daily").contentType(MediaType.APPLICATION_JSON)
			.content(json.writeValueAsString(Map.of("day", day.toString(), "option", option)));
		return web.perform(as == null ? request : request.session(as)).andReturn().getResponse();
	}

	private JsonNode ok(MockHttpServletResponse response) throws Exception {
		assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
		return json.readTree(response.getContentAsString());
	}

	private void refused(MockHttpServletResponse response, int status, String code) throws Exception {
		assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(status);
		assertThat(json.readTree(response.getContentAsString()).at("/issues/0/code").asString()).isEqualTo(code);
	}

	private JsonNode show(MockHttpSession as) throws Exception {
		return ok(web.perform(get("/api/daily").session(as)).andReturn().getResponse());
	}

	private int best(LocalDate day) {
		return bugs.on(day).best();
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
			String body = web.perform(get("/api/daily").session(player)).andReturn().getResponse().getContentAsString();
			assertThat(json.readTree(body).get("outcome").isNull()).isTrue();
			assertThat(body).doesNotContain("lesson", "simplified", "source", "referenceDesigns", "failures", "seed", "best\"", "scores",
					bugs.on(day).problem().lesson().substring(0, 30));
			JsonNode answered = ok(send(player, day, wrong(day))).get("outcome");
			assertThat(answered.get("lesson").asString()).isEqualTo(bugs.on(day).problem().lesson());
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
	void accountsDoNotShareTriesAndNoXpIsEarned() throws Exception {
		MockHttpSession other = signUp("second");
		ok(send(player, MONDAY, best(MONDAY)));
		assertThat(show(other).get("outcome").isNull()).isTrue();
		assertThat(ok(send(other, MONDAY, wrong(MONDAY))).get("streak").asInt()).isZero();
		assertThat(show(player).get("streak").asInt()).isEqualTo(1);
		JsonNode profile = ok(web.perform(get("/api/profile").session(player)).andReturn().getResponse());
		assertThat(profile.at("/progress/xp").asInt()).isZero();
	}
}
