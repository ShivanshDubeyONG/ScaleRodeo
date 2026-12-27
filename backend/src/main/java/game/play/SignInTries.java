package game.play;

import java.time.Duration;
import java.util.Locale;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The sign_in_try table, which slows down password guessing. After 5 wrong passwords for a name, everyone has to wait one
 * minute before that name can be tried again. Names without an account are treated the same, so this does not tell which exist.
 */
@Repository
class SignInTries {

	static final int MOST = 5;

	static final Duration WAIT = Duration.ofMinutes(1);

	/** Wrong passwords this far apart are not counted together. */
	private static final Duration REMEMBERED = Duration.ofMinutes(15);

	private final JdbcClient db;

	SignInTries(JdbcClient db) {
		this.db = db;
	}

	/**
	 * Takes a try before the password is looked at, in one statement, so many at once cannot get more than there are. While
	 * waiting nothing is written, so trying again does not make the wait longer.
	 *
	 * @return seconds to wait, or 0 if the password may be checked
	 */
	long take(String name) {
		db.sql("delete from sign_in_try where name in (select name from sign_in_try where ends_at <= now() for update skip locked)").update();
		int taken = db.sql("""
				insert into sign_in_try as past (name, tries, ends_at) values (:name, 1, now() + make_interval(secs => :remembered))
				on conflict (name) do update set
				    tries = case when past.ends_at <= now() then 1 else past.tries + 1 end,
				    ends_at = now() + make_interval(secs => case when past.ends_at > now() and past.tries + 1 = :most then :wait else :remembered end)
				where past.ends_at <= now() or past.tries < :most""")
			.param("name", key(name))
			.param("most", MOST)
			.param("wait", (double) WAIT.toSeconds())
			.param("remembered", (double) REMEMBERED.toSeconds())
			.update();
		return taken == 1 ? 0 : secondsLeft(name);
	}

	/** After the right password. */
	void forget(String name) {
		db.sql("delete from sign_in_try where name = ?").param(key(name)).update();
	}

	private long secondsLeft(String name) {
		return db.sql("select ceil(extract(epoch from ends_at - now()))::bigint from sign_in_try where name = ?")
			.param(key(name))
			.query(Long.class)
			.optional()
			.map(seconds -> Math.max(1, seconds))
			.orElse(1L);
	}

	private static String key(String name) {
		return name.toLowerCase(Locale.ROOT);
	}
}
