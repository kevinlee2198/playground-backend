package com.wilton.playground.user.service.dto;

import com.wilton.playground.common.shared.AthleticProfileVisibility;
import java.time.LocalDate;
import org.springframework.graphql.data.ArgumentValue;

public class UpdateAthleticProfileRequest {
    private ArgumentValue<LocalDate> birthDate = ArgumentValue.omitted();
    private ArgumentValue<Float> height = ArgumentValue.omitted();
    private ArgumentValue<Float> weight = ArgumentValue.omitted();
    private ArgumentValue<AthleticProfileVisibility> athleticProfileVisibility = ArgumentValue.omitted();

    public ArgumentValue<LocalDate> getBirthDate() {
        return birthDate;
    }

    public void setBirthDate(ArgumentValue<LocalDate> birthDate) {
        this.birthDate = birthDate;
    }

    public ArgumentValue<Float> getHeight() {
        return height;
    }

    public void setHeight(ArgumentValue<Float> height) {
        this.height = height;
    }

    public ArgumentValue<Float> getWeight() {
        return weight;
    }

    public void setWeight(ArgumentValue<Float> weight) {
        this.weight = weight;
    }

    public ArgumentValue<AthleticProfileVisibility> getAthleticProfileVisibility() {
        return athleticProfileVisibility;
    }

    public void setAthleticProfileVisibility(ArgumentValue<AthleticProfileVisibility> athleticProfileVisibility) {
        this.athleticProfileVisibility = athleticProfileVisibility;
    }
}
