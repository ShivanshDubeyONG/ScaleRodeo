package game.play;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import game.play.Errors.Refused;
import game.play.Players.Player;

/** The account table. An account owns one guest, and that guest's attempts are its progress. */
@Repository
class Accounts implements UserDetailsService {

	/** A row of the table, for checking a password. Players has what the rest of the app gets to see. */
	record Account(UUID guestId, String name, String password) implements UserDetails {

		@Override
		public String getUsername() {
			return name;
		}

		@Override
		public String getPassword() {
			return password;
		}

		@Override
		public Collection<? extends GrantedAuthority> getAuthorities() {
			return List.of();
		}
	}

	static class NameTaken extends RuntimeException {
	}

	static class AlreadyClaimed extends RuntimeException {
	}

	private final JdbcClient db;

	private final Attempts attempts;

	Accounts(JdbcClient db, Attempts attempts) {
		this.db = db;
		this.attempts = attempts;
	}

	/** Claims this guest, or a new one if there is none. All or nothing, and a guest can be claimed only once. */
	@Transactional
	Player create(String name, String passwordHash, Optional<UUID> guest) {
		UUID owned = guest.orElseGet(attempts::newGuest);
		try {
			int added = db.sql("insert into account (guest_id, name, password) values (?, ?, ?) on conflict (guest_id) do nothing")
				.params(owned, name, passwordHash)
				.update();
			if (added == 0) {
				throw new AlreadyClaimed();
			}
		}
		catch (DuplicateKeyException sameName) {
			throw new NameTaken();
		}
		return new Player(owned, name);
	}

	/**
	 * A player as others may see them.
	 *
	 * @param hidden whether only friends may open the profile
	 * @param college an id from colleges.json, null if none is chosen
	 */
	record Shown(UUID guestId, String name, boolean hidden, String college) {
	}

	/** Capitals do not matter, as for signing in. */
	Optional<Shown> find(String name) {
		return db.sql("select guest_id, name, hidden, college from account where lower(name) = lower(?)").param(name).query(Shown.class).optional();
	}

	/** The same for a name a player typed in, which may not exist. */
	Shown named(String name) {
		return Optional.ofNullable(name)
			.map(String::strip)
			.flatMap(this::find)
			.orElseThrow(() -> new Refused(HttpStatus.NOT_FOUND, "no_player", "There is no player with that name."));
	}

	Shown get(UUID player) {
		return db.sql("select guest_id, name, hidden, college from account where guest_id = ?").param(player).query(Shown.class).single();
	}

	void change(UUID player, boolean hidden, String college) {
		db.sql("update account set hidden = ?, college = ? where guest_id = ?").params(hidden, college, player).update();
	}

	@Override
	public Account loadUserByUsername(String name) {
		return db.sql("select guest_id, name, password from account where lower(name) = lower(?)")
			.param(name)
			.query(Account.class)
			.optional()
			.orElseThrow(() -> new UsernameNotFoundException("No such account"));
	}
}
