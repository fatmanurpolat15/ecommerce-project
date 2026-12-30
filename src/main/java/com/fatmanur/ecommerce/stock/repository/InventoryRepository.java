package com.fatmanur.ecommerce.stock.repository;

import com.fatmanur.ecommerce.stock.entity.Inventory;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface InventoryRepository extends JpaRepository<Inventory, Long> {
    Optional<Inventory> findByProductId(Long productId);

    @EntityGraph(attributePaths = "product")
    List<Inventory> findByProductIdIn(Collection<Long> productIds);
}
