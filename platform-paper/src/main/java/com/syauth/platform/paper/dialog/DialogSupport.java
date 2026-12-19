package com.syauth.platform.paper.dialog;

import com.syauth.platform.paper.config.SyAuthConfig;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.entity.Player;

/**
 * Runtime-reflection bridge to Paper's native Dialog API ({@code io.papermc.paper.dialog.Dialog},
 * available from Paper 1.21.7). SyAuth compiles against the Paper 1.18.2 API contract, so every
 * dialog type is loaded by name at runtime and only when {@link #isAvailable()} is true; servers
 * without the API never load these classes and use the chat/command fallback instead.
 *
 * <p>Dialog input values are delivered through a {@code DialogActionCallback} proxy; the callback
 * receives the player captured when the dialog was opened and reads the submitted input keys.
 */
public final class DialogSupport implements DialogOpener {

  /** Singleton opener used by the plugin. */
  public static final DialogOpener NATIVE = new DialogSupport();

  public static final String INPUT_PASSWORD = "password";
  public static final String INPUT_CONFIRM = "confirm";

  private static final String DIALOG_CLASS = "io.papermc.paper.dialog.Dialog";
  private static final String DIALOG_LIKE_CLASS = "net.kyori.adventure.dialog.DialogLike";
  private static final String AUDIENCE_CLASS = "net.kyori.adventure.audience.Audience";
  private static final String FACTORY_CLASS = "io.papermc.paper.registry.RegistryBuilderFactory";
  private static final String ENTRY_BUILDER_CLASS =
      "io.papermc.paper.registry.data.dialog.DialogRegistryEntry$Builder";
  private static final String DIALOG_BASE_CLASS =
      "io.papermc.paper.registry.data.dialog.DialogBase";
  private static final String DIALOG_BASE_BUILDER_CLASS =
      "io.papermc.paper.registry.data.dialog.DialogBase$Builder";
  private static final String DIALOG_BODY_CLASS =
      "io.papermc.paper.registry.data.dialog.body.DialogBody";
  private static final String DIALOG_INPUT_CLASS =
      "io.papermc.paper.registry.data.dialog.input.DialogInput";
  private static final String TEXT_INPUT_BUILDER_CLASS =
      "io.papermc.paper.registry.data.dialog.input.TextDialogInput$Builder";
  private static final String ACTION_BUTTON_CLASS =
      "io.papermc.paper.registry.data.dialog.ActionButton";
  private static final String DIALOG_ACTION_CLASS =
      "io.papermc.paper.registry.data.dialog.action.DialogAction";
  private static final String CALLBACK_CLASS =
      "io.papermc.paper.registry.data.dialog.action.DialogActionCallback";
  private static final String CLICK_OPTIONS_CLASS =
      "net.kyori.adventure.text.event.ClickCallback$Options";
  private static final String CLICK_OPTIONS_BUILDER_CLASS =
      "net.kyori.adventure.text.event.ClickCallback$Options$Builder";
  private static final String DIALOG_TYPE_CLASS =
      "io.papermc.paper.registry.data.dialog.type.DialogType";
  private static final String MULTI_ACTION_BUILDER_CLASS =
      "io.papermc.paper.registry.data.dialog.type.MultiActionType$Builder";

  private static final LegacyComponentSerializer LEGACY =
      LegacyComponentSerializer.builder().character('&').hexColors().build();

  private static final boolean AVAILABLE = detect();

  private DialogSupport() {}

  @Override
  public boolean available() {
    return isAvailable();
  }

  @Override
  public boolean showLogin(
      Player player, SyAuthConfig.DialogConfig config, DialogCallbacks callbacks) {
    return DialogSupport.showLoginStatic(player, config, callbacks);
  }

  @Override
  public boolean showRegister(
      Player player, SyAuthConfig.DialogConfig config, DialogCallbacks callbacks) {
    return DialogSupport.showRegisterStatic(player, config, callbacks);
  }

  @Override
  public boolean showStatus(
      Player player,
      String title,
      List<String> statusLines,
      boolean authenticated,
      DialogCallbacks callbacks) {
    return DialogSupport.showStatusStatic(player, title, statusLines, authenticated, callbacks);
  }

  @Override
  public void close(Player player) {
    DialogSupport.closeStatic(player);
  }

  private static boolean detect() {
    try {
      Class.forName(DIALOG_CLASS);
      Class.forName(DIALOG_LIKE_CLASS);
      Class.forName(AUDIENCE_CLASS).getMethod("showDialog", Class.forName(DIALOG_LIKE_CLASS));
      return true;
    } catch (Throwable t) {
      return false;
    }
  }

  /** Returns whether the server exposes the native Dialog API. */
  public static boolean isAvailable() {
    return AVAILABLE;
  }

  private static Component legacy(String text) {
    return LEGACY.deserialize(text == null ? "" : text);
  }

  /**
   * Opens the login dialog.
   *
   * @param player target player
   * @param config dialog configuration
   * @param callbacks action callbacks
   * @return true when the dialog was built and shown
   */
  static boolean showLoginStatic(
      Player player, SyAuthConfig.DialogConfig config, DialogCallbacks callbacks) {
    if (!AVAILABLE) {
      return false;
    }
    try {
      Component title = legacy(config.login().title());
      Component description = legacy(config.login().description());
      List<Object> inputs = List.of(textInput(INPUT_PASSWORD, "Password", 64));
      List<Object> actions = new ArrayList<>();
      actions.add(
          button(
              Component.text("Login"),
              Component.text("Authenticate with your password"),
              customClick(
                  response -> {
                    String password = readText(response, INPUT_PASSWORD);
                    if (password != null) {
                      callbacks.onLogin(player, password);
                    }
                  })));
      if (config.register().enabled()) {
        actions.add(
            button(
                Component.text("Register"),
                Component.text("Create a new account"),
                customClick(response -> callbacks.onSwitchToRegister(player))));
      }
      Object exit =
          button(
              Component.text("Cancel"),
              Component.text("Close this dialog"),
              customClick(response -> callbacks.onCancel(player)));
      return show(player, buildDialog(title, description, inputs, actions, exit));
    } catch (Throwable t) {
      return false;
    }
  }

  /**
   * Opens the registration dialog.
   *
   * @param player target player
   * @param config dialog configuration
   * @param callbacks action callbacks
   * @return true when the dialog was built and shown
   */
  static boolean showRegisterStatic(
      Player player, SyAuthConfig.DialogConfig config, DialogCallbacks callbacks) {
    if (!AVAILABLE) {
      return false;
    }
    try {
      Component title = legacy(config.register().title());
      Component description = legacy(config.register().description());
      List<Object> inputs =
          List.of(
              textInput(INPUT_PASSWORD, "Password", 64),
              textInput(INPUT_CONFIRM, "Confirm password", 64));
      List<Object> actions = new ArrayList<>();
      actions.add(
          button(
              Component.text("Register"),
              Component.text("Create your account"),
              customClick(
                  response -> {
                    String password = readText(response, INPUT_PASSWORD);
                    String confirm = readText(response, INPUT_CONFIRM);
                    callbacks.onRegister(
                        player, password == null ? "" : password, confirm == null ? "" : confirm);
                  })));
      actions.add(
          button(
              Component.text("Back to login"),
              Component.text("Return to the login dialog"),
              customClick(response -> callbacks.onSwitchToLogin(player))));
      Object exit =
          button(
              Component.text("Cancel"),
              Component.text("Close this dialog"),
              customClick(response -> callbacks.onCancel(player)));
      return show(player, buildDialog(title, description, inputs, actions, exit));
    } catch (Throwable t) {
      return false;
    }
  }

  /**
   * Opens an authentication status dialog.
   *
   * @param player target player
   * @param title dialog title
   * @param statusLines status text lines
   * @param authenticated whether a logout button should be shown
   * @param callbacks action callbacks
   * @return true when the dialog was built and shown
   */
  static boolean showStatusStatic(
      Player player,
      String title,
      List<String> statusLines,
      boolean authenticated,
      DialogCallbacks callbacks) {
    if (!AVAILABLE) {
      return false;
    }
    try {
      Component titleComponent = legacy(title);
      String description = String.join("\\n", statusLines);
      List<Object> actions = new ArrayList<>();
      if (authenticated) {
        actions.add(
            button(
                Component.text("Logout"),
                Component.text("End your session"),
                customClick(response -> callbacks.onLogout(player))));
      }
      Object exit =
          button(
              Component.text("Close"),
              Component.text("Close this dialog"),
              customClick(response -> callbacks.onCancel(player)));
      return show(
          player, buildDialog(titleComponent, legacy(description), List.of(), actions, exit));
    } catch (Throwable t) {
      return false;
    }
  }

  /**
   * Closes an open dialog if supported.
   *
   * @param player target player
   */
  static void closeStatic(Player player) {
    if (!AVAILABLE || player == null) {
      return;
    }
    try {
      Class.forName(AUDIENCE_CLASS).getMethod("closeDialog").invoke(player);
    } catch (Throwable ignored) {
      // closing is best effort
    }
  }

  // ---- reflection internals ----

  private static boolean show(Player player, Object dialog) {
    try {
      Method showDialog =
          Class.forName(AUDIENCE_CLASS).getMethod("showDialog", Class.forName(DIALOG_LIKE_CLASS));
      showDialog.invoke(player, dialog);
      return true;
    } catch (Throwable t) {
      return false;
    }
  }

  private static Object buildDialog(
      Component title,
      Component description,
      List<Object> inputs,
      List<Object> actionButtons,
      Object exitButton)
      throws Exception {
    List<Object> body =
        List.of(
            Class.forName(DIALOG_BODY_CLASS)
                .getMethod("plainMessage", Component.class)
                .invoke(null, description));

    Class<?> baseClass = Class.forName(DIALOG_BASE_CLASS);
    Object baseBuilder = baseClass.getMethod("builder", Component.class).invoke(null, title);
    Class<?> baseBuilderClass = Class.forName(DIALOG_BASE_BUILDER_CLASS);
    baseBuilderClass.getMethod("body", List.class).invoke(baseBuilder, body);
    baseBuilderClass.getMethod("inputs", List.class).invoke(baseBuilder, inputs);
    baseBuilderClass.getMethod("canCloseWithEscape", boolean.class).invoke(baseBuilder, true);
    Object base = baseBuilderClass.getMethod("build").invoke(baseBuilder);

    Class<?> typeClass = Class.forName(DIALOG_TYPE_CLASS);
    Object multiBuilder =
        typeClass.getMethod("multiAction", List.class).invoke(null, actionButtons);
    Class<?> multiBuilderClass = Class.forName(MULTI_ACTION_BUILDER_CLASS);
    multiBuilderClass
        .getMethod("exitAction", Class.forName(ACTION_BUTTON_CLASS))
        .invoke(multiBuilder, exitButton);
    multiBuilderClass.getMethod("columns", int.class).invoke(multiBuilder, 1);
    Object type = multiBuilderClass.getMethod("build").invoke(multiBuilder);

    Class<?> factoryClass = Class.forName(FACTORY_CLASS);
    Class<?> entryBuilderClass = Class.forName(ENTRY_BUILDER_CLASS);
    Consumer<Object> consumer =
        factory -> {
          try {
            Object entryBuilder = factoryClass.getMethod("empty").invoke(factory);
            entryBuilderClass
                .getMethod("base", Class.forName(DIALOG_BASE_CLASS))
                .invoke(entryBuilder, base);
            entryBuilderClass.getMethod("type", typeClass).invoke(entryBuilder, type);
          } catch (Exception e) {
            throw new IllegalStateException("dialog builder failure", e);
          }
        };
    @SuppressWarnings("unchecked")
    Consumer<Object> typedConsumer = consumer;
    return Class.forName(DIALOG_CLASS)
        .getMethod("create", Consumer.class)
        .invoke(null, typedConsumer);
  }

  private static Object textInput(String key, String label, int maxLength) throws Exception {
    Object builder =
        Class.forName(DIALOG_INPUT_CLASS)
            .getMethod("text", String.class, Component.class)
            .invoke(null, key, Component.text(label));
    Class<?> builderClass = Class.forName(TEXT_INPUT_BUILDER_CLASS);
    builderClass.getMethod("width", int.class).invoke(builder, 200);
    builderClass.getMethod("maxLength", int.class).invoke(builder, maxLength);
    return builderClass.getMethod("build").invoke(builder);
  }

  private static Object button(Component label, Component tooltip, Object action) throws Exception {
    return Class.forName(ACTION_BUTTON_CLASS)
        .getMethod(
            "create",
            Component.class,
            Component.class,
            int.class,
            Class.forName(DIALOG_ACTION_CLASS))
        .invoke(null, label, tooltip, 150, action);
  }

  private static Object customClick(Consumer<Object> responseHandler) throws Exception {
    Class<?> callbackClass = Class.forName(CALLBACK_CLASS);
    Object callbackProxy =
        Proxy.newProxyInstance(
            callbackClass.getClassLoader(),
            new Class<?>[] {callbackClass},
            (proxy, method, args) -> {
              if ("accept".equals(method.getName()) && args != null && args.length >= 1) {
                responseHandler.accept(args[0]);
                return null;
              }
              if ("toString".equals(method.getName())) {
                return "SyAuthDialogCallback";
              }
              if ("hashCode".equals(method.getName())) {
                return System.identityHashCode(proxy);
              }
              if ("equals".equals(method.getName())) {
                return proxy == args[0];
              }
              return null;
            });

    Object optionsBuilder = Class.forName(CLICK_OPTIONS_CLASS).getMethod("builder").invoke(null);
    Class<?> optionsBuilderClass = Class.forName(CLICK_OPTIONS_BUILDER_CLASS);
    optionsBuilderClass.getMethod("uses", int.class).invoke(optionsBuilder, 1);
    optionsBuilderClass
        .getMethod("lifetime", java.time.temporal.TemporalAmount.class)
        .invoke(optionsBuilder, Duration.ofMinutes(5));
    Object options = optionsBuilderClass.getMethod("build").invoke(optionsBuilder);

    return Class.forName(DIALOG_ACTION_CLASS)
        .getMethod("customClick", callbackClass, Class.forName(CLICK_OPTIONS_CLASS))
        .invoke(null, callbackProxy, options);
  }

  private static String readText(Object responseView, String key) {
    if (responseView == null) {
      return null;
    }
    try {
      Object value =
          Class.forName("io.papermc.paper.dialog.DialogResponseView")
              .getMethod("getText", String.class)
              .invoke(responseView, key);
      return value instanceof String s ? s : null;
    } catch (Throwable t) {
      return null;
    }
  }

  /** Returns a diagnostic description of dialog availability. */
  public static String describeAvailability() {
    return AVAILABLE ? "native-dialogs" : "unavailable";
  }
}
