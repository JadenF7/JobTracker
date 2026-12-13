package com.jobtracker.tracker.link;

public record LinkDraft(String url, String company, String title, Long jobPostingId, Origin origin) {

    public enum Origin {
        STORED("This job is already on JobTracker."),
        JOB_BOARD("Filled in from the company's job board."),
        PAGE_DETAILS("Filled in from the job details on the page. Check them before saving."),
        PAGE_TITLE("Filled in from the page title. Check them before saving."),
        UNREADABLE("We couldn't read that page. Fill in the details yourself."),
        BLOCKED("That address can't be fetched. Fill in the details yourself.");

        private final String message;

        Origin(String message) {
            this.message = message;
        }

        public String message() {
            return message;
        }
    }

    public boolean alreadyStored() {
        return origin == Origin.STORED;
    }
}
