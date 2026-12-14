package kr.co.unipoint.asset.project.application;

import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.project.api.ProjectLookup;
import kr.co.unipoint.asset.project.domain.ProjectRepository;
import kr.co.unipoint.asset.project.domain.TradeDocumentRepository;
import kr.co.unipoint.asset.project.domain.TradeLine;
import org.springframework.stereotype.Component;

/** {@link ProjectLookup} 구현. */
@Component
class ProjectLookups implements ProjectLookup {

    private final ProjectRepository projects;
    private final TradeDocumentRepository documents;

    ProjectLookups(ProjectRepository projects, TradeDocumentRepository documents) {
        this.projects = projects;
        this.documents = documents;
    }

    @Override
    public boolean lockExists(UUID projectId) {
        return projects.lockStatus(projectId).isPresent();
    }

    @Override
    public Optional<ProjectState> lockState(UUID projectId) {
        return projects.findForShare(projectId)
                .map(p -> new ProjectState(p.id(), p.status().name(), p.stock()));
    }

    @Override
    public Optional<DocumentRef> findDocument(UUID documentId) {
        return documents
                .findById(documentId)
                .map(d -> new DocumentRef(d.id(), d.projectId(), d.tradeType().name()));
    }

    @Override
    public Optional<DocumentRef> lockDocument(UUID documentId) {
        return documents
                .findForShare(documentId)
                .map(d -> new DocumentRef(d.id(), d.projectId(), d.tradeType().name()));
    }

    @Override
    public Optional<PricingDocument> lockForPricing(UUID documentId) {
        return documents
                .findForShare(documentId)
                .map(d -> new PricingDocument(
                        d.id(),
                        d.status().name(),
                        d.documentDate(),
                        d.lines().stream().map(TradeLine::id).toList()));
    }
}
