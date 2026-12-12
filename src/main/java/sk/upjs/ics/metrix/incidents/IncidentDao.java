package sk.upjs.ics.metrix.incidents;

import sk.upjs.ics.metrix.pagination.Page;
import sk.upjs.ics.metrix.pagination.PageRequest;

import java.util.List;
import java.util.Optional;

public interface IncidentDao {

    Page<Incident> findAll(PageRequest pageRequest, IncidentStatus statusFilter, Long serverId);

    List<Incident> findRecent(int limit);

    Optional<Incident> findLatestByRuleId(Long ruleId);

    Incident findById(Long id);

    Incident create(Incident incident);

    Incident acknowledge(Long incidentId, Long userId);

    Incident resolve(Long incidentId, Long userId, String resolutionNote);

    void delete(Long id);
}