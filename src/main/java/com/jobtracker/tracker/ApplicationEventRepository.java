package com.jobtracker.tracker;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

interface ApplicationEventRepository extends JpaRepository<ApplicationEvent, Long> {

    List<ApplicationEvent> findByApplicationIdOrderByIdAsc(Long applicationId);
}
