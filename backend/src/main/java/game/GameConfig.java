package game;

import java.io.IOException;
import java.time.Clock;
import java.util.List;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;

import game.engine.Attacks;
import game.engine.Balance;
import game.engine.Components;
import game.engine.Engine;
import game.play.Colleges;
import game.play.QuickFire;
import game.problem.Sandbox;
import game.search.Bot;
import game.search.Reviewer;
import tools.jackson.databind.json.JsonMapper;

/** Reads the balance files and hands them to the engine, which knows nothing about files or Spring. */
@Configuration
class GameConfig {

	@Bean
	Components components(JsonMapper json) throws IOException {
		return json.readValue(new ClassPathResource("components.json").getContentAsByteArray(), Components.class);
	}

	@Bean
	Balance balance(JsonMapper json) throws IOException {
		return json.readValue(new ClassPathResource("balance.json").getContentAsByteArray(), Balance.class);
	}

	@Bean
	Engine engine(Components components, Balance balance) {
		return new Engine(components, balance);
	}

	@Bean
	Attacks attacks(Engine engine, Components components, Balance balance) {
		return new Attacks(engine, components, balance);
	}

	/** What day it is for everyone. */
	@Bean
	Clock clock() {
		return Clock.systemUTC();
	}

	@Bean
	Sandbox sandbox(JsonMapper json) throws IOException {
		return json.readValue(new ClassPathResource("problems/sandbox.json").getContentAsByteArray(), Sandbox.class);
	}

	@Bean
	Colleges colleges(JsonMapper json) throws IOException {
		return json.readValue(new ClassPathResource("colleges.json").getContentAsByteArray(), Colleges.class);
	}

	@Bean
	QuickFire quickFire(JsonMapper json, Balance balance) throws IOException {
		return new QuickFire(balance.quick(), List.of(json.readValue(new ClassPathResource("quick-fire.json").getContentAsByteArray(), QuickFire.Question[].class)));
	}

	@Bean
	Reviewer reviewer(Engine engine, Components components, Balance balance) {
		return new Reviewer(engine, components, balance);
	}

	@Bean
	Bot bot(Engine engine, Components components, Balance balance) {
		return new Bot(engine, components, balance);
	}
}
