package kr.co.unipoint.asset.partner.application;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.partner.api.PartnerLookup;
import kr.co.unipoint.asset.partner.domain.PartnerRepository;
import org.springframework.stereotype.Component;

/** {@link PartnerLookup} 구현. */
@Component
class PartnerLookups implements PartnerLookup {

    private final PartnerQueries queries;
    private final PartnerRepository partners;

    PartnerLookups(PartnerQueries queries, PartnerRepository partners) {
        this.queries = queries;
        this.partners = partners;
    }

    @Override
    public Map<UUID, String> namesOf(Collection<UUID> ids) {
        return ids.isEmpty() ? Map.of() : queries.namesOf(ids);
    }

    @Override
    public Optional<Boolean> lockActive(UUID id) {
        return partners.lockActive(id);
    }
}
