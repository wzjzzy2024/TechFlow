package com.techflow.module.behavior;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class RecommendServiceTest {
    @Test
    void weightsAndAge() {
        double fresh = RecommendService.score(0,0,0);
        assertThat(fresh).isEqualTo(0.2);
        assertThat(RecommendService.score(1,0,0)).isEqualTo(0.7);
        assertThat(RecommendService.score(0,1,0)).isEqualTo(0.5);
        assertThat(RecommendService.score(0,0,168)).isBetween(0.07,0.08);
    }
}
