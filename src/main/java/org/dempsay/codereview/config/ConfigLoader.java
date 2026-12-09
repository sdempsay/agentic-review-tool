package org.dempsay.codereview.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import org.dempsay.utils.exceptional.api.ExceptionalListener;
import org.dempsay.utils.exceptional.api.ExceptionalResource;
import org.dempsay.utils.exceptional.api.ExceptionalResponse;

/**
 * Loads and parses application configuration.
 * 
 * @since 1.0.0
 * @author Shawn Dempsay {@literal <shawn@dempsay.org>}
 */
public final class ConfigLoader {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final Path DEFAULT_USER_CONFIG =
      Paths.get(System.getProperty("user.home"), ".code-review", "config.json");

  private ConfigLoader() {
  }

  /**
   * Loads configuration or resources.
   * 
   * @param explicitConfigPath the explicitConfigPath
   * @return the result
   * @since 1.0.0
 */
  public static ExceptionalResponse<AppConfig> load(final Path explicitConfigPath) {
    return load(explicitConfigPath, null);
  }

  /**
   * Loads configuration or resources.
   * 
   * @param explicitConfigPath the explicitConfigPath
   * @param listener the listener
   * @return the result
   * @since 1.0.0
 */
  public static ExceptionalResponse<AppConfig> load(
      final Path explicitConfigPath,
      final ExceptionalListener listener
  ) {
    return load(explicitConfigPath, DEFAULT_USER_CONFIG, listener);
  }

  static ExceptionalResponse<AppConfig> load(
      final Path explicitConfigPath,
      final Path userConfigPath,
      final ExceptionalListener listener
  ) {
    final Path configPath = resolveConfigPath(explicitConfigPath, userConfigPath);
    return readConfig(configPath, listener)
        .chain((readListener, root) -> ExceptionalResponse.success(toAppConfig(root)), listener);
  }

  /**
   * Describes which config file was loaded.
   * 
   * @param explicitConfigPath the explicitConfigPath
   * @return the result
   * @since 1.0.0
 */
  public static String describeSource(final Path explicitConfigPath) {
    if (explicitConfigPath != null) {
      return explicitConfigPath.toAbsolutePath().toString();
    }
    if (Files.isRegularFile(DEFAULT_USER_CONFIG)) {
      return DEFAULT_USER_CONFIG.toAbsolutePath().toString();
    }
    return "bundled classpath:/default-config.json (rebuild with mvn package after edits)";
  }

  private static Path resolveConfigPath(final Path explicitConfigPath, final Path userConfigPath) {
    if (explicitConfigPath != null) {
      return explicitConfigPath;
    }
    if (Files.isRegularFile(userConfigPath)) {
      return userConfigPath;
    }
    return null;
  }

  private static ExceptionalResponse<JsonNode> readConfig(
      final Path configPath,
      final ExceptionalListener listener
  ) {
    if (configPath != null) {
      return ExceptionalResource.of(
          () -> Files.newBufferedReader(configPath),
          MAPPER::readTree
      ).execute()
          .chain((readListener, root) -> ExceptionalResponse.success(root), listener);
    }

    return ExceptionalResource.of(
        ConfigLoader::openDefaultConfigStream,
        MAPPER::readTree
    ).execute()
        .chain((readListener, root) -> ExceptionalResponse.success(root), listener);
  }

  private static InputStream openDefaultConfigStream() {
    final InputStream input = ConfigLoader.class.getResourceAsStream("/default-config.json");
    if (input == null) {
      throw new IllegalStateException("Bundled default-config.json is missing from the classpath");
    }
    return input;
  }

  private static AppConfig toAppConfig(final JsonNode root) {
    final JsonNode modelNode = root.path("model");
    final ModelConfig model = new ModelConfig(
        requiredText(modelNode, "provider"),
        requiredText(modelNode, "name"),
        modelNode.path("temperature").asDouble(0.2),
        optionalText(modelNode, "baseUrl"),
        modelNode.path("timeoutSeconds").asInt(0),
        optionalText(modelNode, "apiKey")
    );
    final String rulesDir = requiredText(root, "rulesDir");
    final int maxTokens = root.path("maxTokens").asInt(8000);
    final int reviewMaxTokens = root.path("reviewMaxTokens").asInt(4096);
    final int maxDiffKb = root.path("maxDiffKb").asInt(512);
    final int maxAgentDiffKb = root.path("maxAgentDiffKb").asInt(256);
    final int maxFilesPerAgent = root.path("maxFilesPerAgent").asInt(0);
    final List<String> repoExcludeExtensions = readStringList(root, "repoExcludeExtensions");
    return new AppConfig(
        model,
        expandHome(rulesDir),
        maxTokens,
        reviewMaxTokens,
        maxDiffKb,
        maxAgentDiffKb,
        maxFilesPerAgent,
        repoExcludeExtensions
    );
  }

  private static List<String> readStringList(final JsonNode root, final String field) {
    final JsonNode node = root.path(field);
    if (!node.isArray()) {
      return List.of();
    }

    final List<String> values = new ArrayList<>();
    for (final JsonNode item : node) {
      if (item.isTextual() && !item.asText().isBlank()) {
        values.add(item.asText());
      }
    }
    return List.copyOf(values);
  }

  private static String optionalText(final JsonNode node, final String field) {
    final JsonNode value = node.path(field);
    return value.isTextual() ? value.asText() : null;
  }

  private static String requiredText(final JsonNode node, final String field) {
    final JsonNode value = node.path(field);
    if (!value.isTextual() || value.asText().isBlank()) {
      throw new IllegalArgumentException("Config field '" + field + "' is required");
    }
    return value.asText();
  }

  static Path expandHome(final String path) {
    if (path.startsWith("~/")) {
      return Paths.get(System.getProperty("user.home"), path.substring(2));
    }
    if ("~".equals(path)) {
      return Paths.get(System.getProperty("user.home"));
    }
    return Paths.get(path);
  }
}