package game.play;

import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import game.play.Matches.Open;

/** The supply_crate table. {@link Matches#finish} writes a crate, and this is about what becomes of it. */
@Repository
class Crates {

	private final JdbcClient db;

	Crates(JdbcClient db) {
		this.db = db;
	}

	/** Whether this match earned one, and if so, whether it is open. */
	Optional<Boolean> openedFrom(UUID match) {
		return db.sql("select opened_at is not null from supply_crate where match_id = ?").param(match).query(Boolean.class).optional();
	}

	/** The match with a crate that this player has not opened yet. */
	Optional<Open> waiting(UUID guest) {
		return db.sql("""
				select played.id as match, played.mode from supply_crate join casual_match played on played.id = supply_crate.match_id
				where supply_crate.guest_id = ? and opened_at is null""").param(guest).query(Open.class).optional();
	}

	/** Opening it again changes nothing. False if this match did not earn one. */
	boolean open(UUID match) {
		return db.sql("update supply_crate set opened_at = coalesce(opened_at, now()) where match_id = ?").param(match).update() == 1;
	}

	/** Whether this player has what is in a crate. */
	boolean hasOpened(UUID guest) {
		return db.sql("select exists (select 1 from supply_crate where guest_id = ? and opened_at is not null)")
			.param(guest)
			.query(Boolean.class)
			.single();
	}
}
