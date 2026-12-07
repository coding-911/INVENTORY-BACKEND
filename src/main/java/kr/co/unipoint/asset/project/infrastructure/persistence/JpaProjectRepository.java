package kr.co.unipoint.asset.project.infrastructure.persistence;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.project.domain.Project;
import kr.co.unipoint.asset.project.domain.ProjectRepository;
import kr.co.unipoint.asset.project.domain.ProjectStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

/** {@link ProjectRepository}의 Spring Data 구현. */
interface JpaProjectRepository extends JpaRepository<Project, UUID>, ProjectRepository {

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Project p WHERE p.id = :id")
    Optional<Project> findForUpdate(UUID id);

    @Override
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("SELECT p FROM Project p WHERE p.id = :id")
    Optional<Project> findForShare(UUID id);

    @Override
    default Optional<ProjectStatus> lockStatus(UUID id) {
        return lockStatusText(id).map(ProjectStatus::valueOf);
    }

    @Query(
            value = "SELECT status FROM project.projects WHERE id = :id AND deleted_at IS NULL FOR SHARE",
            nativeQuery = true)
    Optional<String> lockStatusText(UUID id);
}
