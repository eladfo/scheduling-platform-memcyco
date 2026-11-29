package com.memcyco.scheduler.run;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RunRepository extends JpaRepository<Run, UUID> {
	List<Run> findByScheduleIdOrderByFireTimeDesc(UUID scheduleId);
	long countByScheduleId(UUID scheduleId);
}
