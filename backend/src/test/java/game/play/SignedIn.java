package game.play;

import java.util.List;
import java.util.UUID;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import game.play.Accounts.Account;

/** Makes a request come from a player with an account, for tests that are not about signing in. */
final class SignedIn {

	static RequestPostProcessor as(UUID guest) {
		Account account = new Account(guest, "tester", "");
		return request -> {
			request.getSession()
				.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
						new SecurityContextImpl(UsernamePasswordAuthenticationToken.authenticated(account, null, List.of())));
			return request;
		};
	}

	private SignedIn() {
	}
}
