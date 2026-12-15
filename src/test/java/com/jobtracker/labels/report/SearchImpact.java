package com.jobtracker.labels.report;

record SearchImpact(String name, int before, int after, int entered, int left,
                    int recentBefore, int recentAfter, int recentEntered, int recentLeft) {
}
