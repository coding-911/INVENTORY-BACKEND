package kr.co.unipoint.asset.user.domain;

/** RoleChange 저장소. 쌓기만 한다. 구현은 {@code infrastructure/persistence}. */
public interface RoleChangeRepository {

    RoleChange save(RoleChange change);
}
