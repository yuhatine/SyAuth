package com.swiftlogin.platform.paper.config;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

public sealed interface ConfigLoadResult {

  boolean isValid();

  Optional<SwiftLoginConfig> config();

  List<String> errors();

  List<String> warnings();

  record Success(SwiftLoginConfig configValue, List<String> warningList)
      implements ConfigLoadResult {
    public Success {
      warningList = Collections.unmodifiableList(warningList);
    }

    @Override
    public boolean isValid() {
      return true;
    }

    @Override
    public Optional<SwiftLoginConfig> config() {
      return Optional.of(configValue);
    }

    @Override
    public List<String> errors() {
      return Collections.emptyList();
    }

    @Override
    public List<String> warnings() {
      return warningList;
    }
  }

  record Failure(List<String> errorList, List<String> warningList) implements ConfigLoadResult {
    public Failure {
      errorList = Collections.unmodifiableList(errorList);
      warningList = Collections.unmodifiableList(warningList);
    }

    @Override
    public boolean isValid() {
      return false;
    }

    @Override
    public Optional<SwiftLoginConfig> config() {
      return Optional.empty();
    }

    @Override
    public List<String> errors() {
      return errorList;
    }

    @Override
    public List<String> warnings() {
      return warningList;
    }
  }
}
