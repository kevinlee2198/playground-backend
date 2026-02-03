package com.wilton.playground.core.service.dto;

import java.util.Set;
import org.springframework.graphql.data.ArgumentValue;

public class UpdateTeamInstanceRequest {
    private Long id;
    private ArgumentValue<String> name = ArgumentValue.omitted();
    private ArgumentValue<String> description = ArgumentValue.omitted();
    private ArgumentValue<Set<Long>> playerIds = ArgumentValue.omitted();

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public ArgumentValue<String> getName() {
        return name;
    }

    public void setName(ArgumentValue<String> name) {
        this.name = name;
    }

    public ArgumentValue<String> getDescription() {
        return description;
    }

    public void setDescription(ArgumentValue<String> description) {
        this.description = description;
    }

    public ArgumentValue<Set<Long>> getPlayerIds() {
        return playerIds;
    }

    public void setPlayerIds(ArgumentValue<Set<Long>> playerIds) {
        this.playerIds = playerIds;
    }
}
