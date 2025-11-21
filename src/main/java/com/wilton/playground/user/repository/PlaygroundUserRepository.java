package com.wilton.playground.user.repository;

import com.wilton.playground.user.domain.PlaygroundUser;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PlaygroundUserRepository extends JpaRepository<PlaygroundUser, String> {}
