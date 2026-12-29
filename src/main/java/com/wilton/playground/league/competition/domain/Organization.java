package com.wilton.playground.league.competition.domain;

import com.wilton.playground.league.shared.domain.Community;
import com.wilton.playground.league.shared.domain.CommunityKind;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

@Entity
@Table(name = "organization")
@DiscriminatorValue("ORGANIZATION")
public class Organization extends Community {

    @Override
    public CommunityKind getKind() {
        return CommunityKind.ORGANIZATION;
    }
}
