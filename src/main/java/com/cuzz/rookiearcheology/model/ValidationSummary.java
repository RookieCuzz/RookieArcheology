package com.cuzz.rookiearcheology.model;

public record ValidationSummary(int sites, int toggles, int errors, int warnings) {
    public boolean valid() {
        return errors == 0;
    }
}
