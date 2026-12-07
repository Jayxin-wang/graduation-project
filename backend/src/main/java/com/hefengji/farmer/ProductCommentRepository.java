package com.hefengji.farmer;

import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;

public interface ProductCommentRepository extends JpaRepository<ProductComment, Long> {
    Page<ProductComment> findByFarmerId(Long farmerId, Pageable pageable);
    Optional<ProductComment> findByIdAndFarmerId(Long id, Long farmerId);
}
