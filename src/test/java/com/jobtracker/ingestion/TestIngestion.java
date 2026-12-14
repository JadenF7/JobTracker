package com.jobtracker.ingestion;

import com.jobtracker.jobs.CompanyRepository;
import org.springframework.context.ApplicationContext;

import java.time.Duration;
import java.util.List;

public final class TestIngestion {

    private TestIngestion() {
    }

    public static IngestionService service(ApplicationContext context, JobSource... sources) {
        return new IngestionService(List.of(sources), context.getBean(CompanyRepository.class),
                context.getBean(JobPostingWriter.class), new IngestionProperties(Duration.ZERO, Duration.ofHours(24)),
                context);
    }
}
