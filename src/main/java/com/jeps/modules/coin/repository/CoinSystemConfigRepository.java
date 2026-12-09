package com.jeps.modules.coin.repository;

import com.jeps.modules.coin.entity.CoinSystemConfig;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CoinSystemConfigRepository extends JpaRepository<CoinSystemConfig, Short> {
}
