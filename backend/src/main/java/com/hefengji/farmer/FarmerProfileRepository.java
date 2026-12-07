package com.hefengji.farmer;

import org.springframework.data.jpa.repository.JpaRepository;

/** One editable profile row per farmer account. */
public interface FarmerProfileRepository extends JpaRepository<FarmerProfile, Long> {}
