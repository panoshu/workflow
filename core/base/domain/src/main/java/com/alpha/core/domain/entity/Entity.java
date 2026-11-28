package com.alpha.core.domain.entity;

import com.alpha.core.types.Identifier;

import java.util.Objects;

/**
 * 领域实体基类。
 *
 * @param <ID> 实体身份标识类型
 */
public abstract class Entity<ID extends Identifier<?>> {

  private final ID id;

  protected Entity(ID id) {
    this.id = Objects.requireNonNull(id, "id must not be null");
  }

  public final ID id() {
    return id;
  }

  /**
   * 实体相等性基于身份标识。
   */
  @Override
  public final boolean equals(Object obj) {
    if (this == obj) {
      return true;
    }

    if (obj == null || getClass() != obj.getClass()) {
      return false;
    }

    Entity<?> entity = (Entity<?>) obj;
    return id.equals(entity.id);
  }

  @Override
  public final int hashCode() {
    return Objects.hash(getClass(), id);
  }
}
