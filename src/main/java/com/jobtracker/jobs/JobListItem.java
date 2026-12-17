package com.jobtracker.jobs;

import com.jobtracker.labels.RoleFamily;
import com.jobtracker.labels.Seniority;
import com.jobtracker.locations.WorkplaceType;

import java.time.Duration;
import java.time.Instant;

public record JobListItem(long id, String title, String companyName, String location, boolean remote,
                          String url, Instant postedAt, RoleFamily roleFamily, Seniority seniority,
                          boolean boardDated, WorkplaceType workplace) {

    public JobListItem(long id, String title, String companyName, String location, boolean remote, String url,
                       Instant postedAt, RoleFamily roleFamily, Seniority seniority, boolean boardDated) {
        this(id, title, companyName, location, remote, url, postedAt, roleFamily, seniority, boardDated, null);
    }

    /** The workplace to show: the resolved one, else the board's remote flag, else nothing. */
    public String workplaceLabel() {
        if (workplace != null && workplace != WorkplaceType.UNKNOWN) {
            return workplace.label();
        }
        return remote ? WorkplaceType.REMOTE.label() : null;
    }

    public String dateLabel() {
        return (boardDated ? "Posted " : "Added ") + postedAgo();
    }

    public String postedAgo() {
        Duration age = Duration.between(postedAt, Instant.now());
        if (age.toMinutes() < 1) {
            return "just now";
        }
        if (age.toHours() < 1) {
            return age.toMinutes() + " min ago";
        }
        if (age.toDays() < 1) {
            return age.toHours() + " h ago";
        }
        return age.toDays() + " d ago";
    }
}
