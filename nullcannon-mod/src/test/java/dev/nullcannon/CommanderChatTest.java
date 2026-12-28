package dev.nullcannon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CommanderChatTest {
	@Test
	void extractsRussianSelfKillOrderAndRecognizesIt() {
		String command = CommanderChat.extractCommand("нулл убейте меня");

		assertEquals("убейте меня", command);
		assertTrue(CannonSession.isOwnerSelfCommand(command));
	}

	@Test
	void acceptsRussianPrefixSeparatorWithoutChangingTheSelfKillOrder() {
		String command = CommanderChat.extractCommand("нулл: убейте меня");

		assertEquals("убейте меня", command);
		assertTrue(CannonSession.isOwnerSelfCommand(command));
	}
}
