package com.jam2in.arcus.session;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ArcusSessionMapperTest {
    @Test
    @DisplayName("SessionMapper equals")
    public void equals(){
        ArcusSessionMapper asd = new ArcusSessionMapper("asd");
        Assertions.assertEquals(asd, new ArcusSessionMapper("asd"));
    }

}