package com.appscrip.ops.repository;

import com.appscrip.ops.domain.enums.IncidentState;
import com.appscrip.ops.domain.model.Incident;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface IncidentRepository extends JpaRepository<Incident, Long> {

    Optional<Incident> findFirstByDedupKeyAndStateInOrderByOpenedAtDesc(
            String dedupKey, Collection<IncidentState> states);

    Optional<Incident> findFirstByDedupKeyAndStateOrderByResolvedAtDesc(
            String dedupKey, IncidentState state);

    List<Incident> findByStateOrderByLastTriggeredAtDesc(IncidentState state, Pageable pageable);

    List<Incident> findAllByOrderByLastTriggeredAtDesc(Pageable pageable);

    List<Incident> findByDeviceIdOrderByLastTriggeredAtDesc(String deviceId, Pageable pageable);

    long countByState(IncidentState state);

    long countByStateIn(Collection<IncidentState> states);
}

