package com.hefengji.shopping;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface FavoriteItemRepository extends JpaRepository<FavoriteItem, FavoriteItemId> {
    List<FavoriteItem> findByUser_IdOrderByCreatedAtDesc(Long userId);
    void deleteByUser_Id(Long userId);
}
