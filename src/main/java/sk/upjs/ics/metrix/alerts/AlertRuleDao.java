package sk.upjs.ics.metrix.alerts;

import java.util.List;

public interface AlertRuleDao {

    List<AlertRule> findAll();

    List<AlertRule> findByServerId(Long serverId);

    List<AlertRule> findActiveByServerId(Long serverId);

    AlertRule findById(Long id);

    AlertRule create(AlertRule rule);

    AlertRule update(AlertRule rule);

    void setActive(Long id, boolean active);

    void delete(Long id);
}