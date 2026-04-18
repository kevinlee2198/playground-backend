package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.GuestParticipant;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GuestParticipantRepository extends JpaRepository<GuestParticipant, Long> {}
