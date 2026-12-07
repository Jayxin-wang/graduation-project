package com.hefengji.shopping;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface CartItemRepository extends JpaRepository<CartItem, CartItemId> {
    List<CartItem> findByUser_IdOrderByUpdatedAtDesc(Long userId);
    void deleteByUser_Id(Long userId);
}
