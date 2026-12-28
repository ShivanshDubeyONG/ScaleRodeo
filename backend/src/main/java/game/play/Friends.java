package game.play;

import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import game.engine.Balance;

/** The friend and challenge tables. */
@Repository
class Friends {

	/** What one player is to another. */
	enum Relation {
		NONE, YOU,
		/** Asked, and not answered yet. */
		SENT,
		/** The other one asked. */
		RECEIVED, FRIENDS
	}

	/** Finds the one row of a pair, whichever of the two asked. */
	private static final String PAIR = "least(from_id, to_id) = least(:me, :other) and greatest(from_id, to_id) = greatest(:me, :other)";

	private final JdbcClient db;

	private final Balance.Ranked ranked;

	Friends(JdbcClient db, Balance balance) {
		this.db = db;
		this.ranked = balance.ranked();
	}

	/** Asks this player, or says yes if they asked first. One statement, so two players who ask each other at once become friends. */
	void add(UUID me, UUID other) {
		db.sql("""
				insert into friend (from_id, to_id) values (?, ?)
				on conflict (least(from_id, to_id), greatest(from_id, to_id))
				do update set accepted = friend.accepted or friend.from_id <> excluded.from_id""").params(me, other).update();
	}

	/** Ends a friendship, says no to a request or takes one back. */
	void remove(UUID me, UUID other) {
		db.sql("delete from friend where " + PAIR).param("me", me).param("other", other).update();
	}

	Relation relation(UUID me, UUID other) {
		if (me.equals(other)) {
			return Relation.YOU;
		}
		return db.sql("select case when accepted then 'FRIENDS' when from_id = :me then 'SENT' else 'RECEIVED' end from friend where " + PAIR)
			.param("me", me)
			.param("other", other)
			.query(Relation.class)
			.optional()
			.orElse(Relation.NONE);
	}

	/** @param rating null without a finished Ranked match */
	record Other(String name, Relation relation, Integer rating) {
	}

	/** Friends and open requests, by name. */
	List<Other> all(UUID me) {
		return db.sql("""
				select account.name, case when accepted then 'FRIENDS' when from_id = :me then 'SENT' else 'RECEIVED' end as relation,
				    (select :start + sum(rating_change)::int from casual_match
				        where guest_id = account.guest_id and mode = 'RANKED' and outcome is not null and accepted) as rating
				from friend join account on account.guest_id = case when from_id = :me then to_id else from_id end
				where :me in (from_id, to_id) order by lower(account.name)""")
			.param("me", me)
			.param("start", ranked.startRating())
			.query(Other.class)
			.list();
	}

	void send(UUID match, UUID to) {
		db.sql("insert into challenge (match_id, to_id) values (?, ?) on conflict do nothing").params(match, to).update();
	}

	record Challenge(UUID match, String from) {
	}

	/** Challenges from friends that this player has not taken up yet, latest first. */
	List<Challenge> challenges(UUID me) {
		return db.sql("""
				select challenge.match_id as match, account.name as "from"
				from challenge join casual_match played on played.id = challenge.match_id join account on account.guest_id = played.guest_id
				where challenge.to_id = :me
				    and exists (select 1 from friend where accepted
				        and least(from_id, to_id) = least(:me, played.guest_id) and greatest(from_id, to_id) = greatest(:me, played.guest_id))
				    and not exists (select 1 from casual_match mine where mine.guest_id = :me and mine.saved_from = played.id)
				order by challenge.created_at desc""").param("me", me).query(Challenge.class).list();
	}
}
