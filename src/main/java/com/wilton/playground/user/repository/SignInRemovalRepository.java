package com.wilton.playground.user.repository;

import com.wilton.playground.user.domain.SignInRemoval;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SignInRemovalRepository extends JpaRepository<SignInRemoval, String> {}
