package com.jobtracker.jobs;

import com.jobtracker.labels.RoleFamily;
import com.jobtracker.labels.Seniority;
import com.jobtracker.locations.WorkplaceType;
import com.jobtracker.search.SearchSql;
import org.springframework.data.domain.Limit;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class JobSearch {

    static final int PAGE_SIZE = 50;

    private final JobPostingRepository postings;
    private final CompanyRepository companies;
    private final JdbcClient jdbc;

    JobSearch(JobPostingRepository postings, CompanyRepository companies, JdbcClient jdbc) {
        this.postings = postings;
        this.companies = companies;
        this.jdbc = jdbc;
    }

    public JobPage search(JobFilter filter, JobCursor after) {
        return search(filter, after, null);
    }

    public JobPage search(JobFilter filter, JobCursor after, Long viewerId) {
        SearchSql.Condition condition = SearchSql.where(filter.criteria());
        Map<String, Object> params = new LinkedHashMap<>(condition.params());
        Instant postedSince = filter.postedSince(Instant.now());
        String where = condition.sql();
        if (filter.hideTracked() && viewerId != null) {
            where += "\n  AND NOT EXISTS (SELECT 1 FROM applications a WHERE a.job_posting_id = p.id AND a.user_id = :viewer)";
            params.put("viewer", viewerId);
        }
        if (postedSince != null) {
            where += "\n  AND coalesce(p.posted_at, p.first_seen_at) >= :postedSince";
            params.put("postedSince", Timestamp.from(postedSince));
        }
        String page = where;
        if (after != null) {
            page += """

                      AND (coalesce(p.posted_at, p.first_seen_at) < :afterAt
                           OR (coalesce(p.posted_at, p.first_seen_at) = :afterAt AND p.id < :afterId))""";
        }
        List<JobListItem> rows = jdbc.sql("""
                        SELECT p.id, p.title, c.name, p.location, p.remote, p.url,
                               coalesce(p.posted_at, p.first_seen_at) AS sorted_at, p.role_family, p.seniority,
                               p.posted_at IS NOT NULL AS board_dated, p.workplace_type
                        FROM job_postings p JOIN companies c ON c.id = p.company_id
                        WHERE %s
                        ORDER BY coalesce(p.posted_at, p.first_seen_at) DESC, p.id DESC
                        LIMIT %d""".formatted(page, PAGE_SIZE + 1))
                .params(params)
                .param("afterAt", after == null ? null : Timestamp.from(after.sortedAt()))
                .param("afterId", after == null ? 0 : after.id())
                .query((rs, n) -> new JobListItem(rs.getLong("id"), rs.getString("title"), rs.getString("name"),
                        rs.getString("location"), rs.getBoolean("remote"), rs.getString("url"),
                        rs.getTimestamp("sorted_at").toInstant(), RoleFamily.valueOf(rs.getString("role_family")),
                        Seniority.valueOf(rs.getString("seniority")), rs.getBoolean("board_dated"),
                        rs.getString("workplace_type") == null ? null
                                : WorkplaceType.valueOf(rs.getString("workplace_type"))))
                .list();
        boolean more = rows.size() > PAGE_SIZE;
        List<JobListItem> shown = more ? rows.subList(0, PAGE_SIZE) : rows;
        long total = jdbc.sql("SELECT count(*) FROM job_postings p WHERE " + where)
                .params(params).query(Long.class).single();
        return new JobPage(shown, total, more ? JobCursor.after(shown.getLast()) : null, after != null);
    }

    public Optional<JobListItem> find(long id) {
        return postings.findItem(id);
    }

    public boolean isOpen(long id) {
        return postings.findById(id).map(JobPosting::isActive).orElse(false);
    }

    public Optional<JobListItem> findByUrl(String url) {
        return postings.findItemsByUrl(url, Limit.of(1)).stream().findFirst();
    }

    public Optional<JobListItem> findOnBoard(Source source, String boardSlug, String externalId) {
        return postings.findItemOnBoard(source, boardSlug, externalId);
    }

    public Optional<JobListItem> findBySourceAndExternalId(Source source, String externalId) {
        return postings.findItemsBySourceAndExternalId(source, externalId, Limit.of(1)).stream().findFirst();
    }

    public Optional<String> companyName(Source source, String boardSlug) {
        return companies.findFirstBySourceAndBoardSlugIgnoreCase(source, boardSlug).map(Company::getName);
    }
}
