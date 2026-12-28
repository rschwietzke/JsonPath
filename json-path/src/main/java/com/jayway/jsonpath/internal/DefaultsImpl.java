package com.jayway.jsonpath.internal;

import com.jayway.jsonpath.Configuration.Defaults;
import com.jayway.jsonpath.Option;
import com.jayway.jsonpath.spi.json.JsonProvider;
import com.jayway.jsonpath.spi.json.JsonSmartJsonProvider;
import com.jayway.jsonpath.spi.mapper.JsonSmartMappingProvider;
import com.jayway.jsonpath.spi.mapper.MappingProvider;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

public final class DefaultsImpl implements Defaults {

  public static final DefaultsImpl INSTANCE = new DefaultsImpl();

  private final JsonProvider jsonProvider = new JsonSmartJsonProvider();
  private final MappingProvider mappingProvider = new JsonSmartMappingProvider();
  private final Set<Option> options = Collections.unmodifiableSet(EnumSet.noneOf(Option.class));

  @Override
  public JsonProvider jsonProvider() {
    return jsonProvider;
  }

  @Override
  public Set<Option> options() {
    return options;
  }

  @Override
  public MappingProvider mappingProvider() {
    return mappingProvider;
  }

  private DefaultsImpl() {
  }

}
