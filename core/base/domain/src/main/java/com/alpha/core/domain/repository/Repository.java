package com.alpha.core.domain.repository;

import com.alpha.core.domain.entity.AggregateRoot;
import com.alpha.core.types.Identifier;

import java.util.Optional;

/**
 * 领域仓库标记接口。
 * <p>
 * 具体查询、保存等业务能力由业务领域仓库定义。
 */
public interface Repository<T extends AggregateRoot<ID>, ID extends Identifier<?>> {
  Optional<T> load(ID id);

  void save(T aggregateRoot);
}
