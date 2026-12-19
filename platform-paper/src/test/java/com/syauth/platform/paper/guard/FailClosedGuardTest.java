package com.swiftlogin.platform.paper.guard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.swiftlogin.platform.paper.message.MessageCatalog;
import com.swiftlogin.platform.paper.message.MessageService;
import java.lang.reflect.Proxy;
import java.net.InetAddress;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerLoginEvent;
import org.junit.jupiter.api.Test;

class FailClosedGuardTest {

  @Test
  void getUnavailableMessageFallsBackToHardcodedEnglishWhenMessageServiceNull() {
    FailClosedGuard guard = new FailClosedGuard(null);
    Component message = guard.getUnavailableMessage();
    assertNotNull(message);
    String plain = PlainTextComponentSerializer.plainText().serialize(message);
    assertTrue(plain.contains("temporarily unavailable"));
  }

  @Test
  void getUnavailableMessageRendersFromCatalogWhenServicePresent() {
    MessageCatalog catalog =
        new MessageCatalog(
            Map.of("error.unavailable", "&cAuthentication service is currently unavailable."),
            Map.of(),
            msg -> {});
    MessageService service = new MessageService(catalog);
    FailClosedGuard guard = new FailClosedGuard(service);

    Component message = guard.getUnavailableMessage();
    String plain = PlainTextComponentSerializer.plainText().serialize(message);
    assertTrue(plain.contains("currently unavailable"));
  }

  @Test
  void onAsyncPlayerPreLoginDisallowsWithKickOther() throws Exception {
    FailClosedGuard guard = new FailClosedGuard(null);
    com.destroystokyo.paper.profile.PlayerProfile profile =
        (com.destroystokyo.paper.profile.PlayerProfile)
            Proxy.newProxyInstance(
                com.destroystokyo.paper.profile.PlayerProfile.class.getClassLoader(),
                new Class<?>[] {com.destroystokyo.paper.profile.PlayerProfile.class},
                (proxy, method, args) -> null);

    InetAddress address = InetAddress.getByName("127.0.0.1");
    AsyncPlayerPreLoginEvent event =
        new AsyncPlayerPreLoginEvent(
            "TestUser", address, address, UUID.randomUUID(), profile, "localhost");

    guard.onAsyncPlayerPreLogin(event);

    assertEquals(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, event.getLoginResult());
    String kickMessage = PlainTextComponentSerializer.plainText().serialize(event.kickMessage());
    assertTrue(kickMessage.contains("temporarily unavailable"));
  }

  @Test
  void onPlayerLoginDisallowsWithKickOther() throws Exception {
    FailClosedGuard guard = new FailClosedGuard(null);
    Player mockPlayer =
        (Player)
            Proxy.newProxyInstance(
                Player.class.getClassLoader(),
                new Class<?>[] {Player.class},
                (proxy, method, args) -> null);

    PlayerLoginEvent event =
        new PlayerLoginEvent(mockPlayer, "localhost", InetAddress.getByName("127.0.0.1"));

    guard.onPlayerLogin(event);

    assertEquals(PlayerLoginEvent.Result.KICK_OTHER, event.getResult());
    String kickMessage = PlainTextComponentSerializer.plainText().serialize(event.kickMessage());
    assertTrue(kickMessage.contains("temporarily unavailable"));
  }
}
