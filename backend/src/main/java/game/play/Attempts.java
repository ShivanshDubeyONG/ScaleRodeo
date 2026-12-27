package game.play;

import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import game.engine.Design;
import game.engine.Result.Score;
import tools.jackson.databind.json.JsonMapper;

/** The guest and attempt tables. */
@Repository
class Attempts {

	record Best(String levelId, int score, int stars) {
	}

	private final JdbcClient db;

	private final JsonMapper json;

	Attempts(JdbcClient db, JsonMapper json) {
		this.db = db;
		this.json = json;
	}

	/** Whether this guest exists and no account owns it. */
	boolean guestIsFree(UUID guest) {
		return db
			.sql("select count(*) from guest where id = ? and not exists (select 1 from account where guest_id = guest.id)")
			.param(guest)
			.query(Integer.class)
			.single() > 0;
	}

	UUID newGuest() {
		UUID guest = UUID.randomUUID();
		db.sql("insert into guest (id) values (?)").param(guest).update();
		return guest;
	}

	void save(UUID guest, String levelId, Design design, Score score) {
		db.sql("insert into attempt (guest_id, level_id, design, score, stars) values (?, ?, ?::jsonb, ?, ?)")
			.params(guest, levelId, json.writeValueAsString(design), score.total(), score.stars())
			.update();
	}

	/** This guest's best attempt at each level, by level id. */
	Map<String, Best> best(UUID guest) {
		return db
			.sql("select level_id, max(score) as score, max(stars) as stars from attempt where guest_id = ? group by level_id")
			.param(guest)
			.query(Best.class)
			.list() // query().stream() would hold its connection open
			.stream()
			.collect(Collectors.toMap(Best::levelId, best -> best));
	}
}
