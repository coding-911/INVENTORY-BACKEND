package kr.co.unipoint.asset.user.domain;

/** UserChange 저장소. 쌓기만 한다. 구현은 {@code infrastructure/persistence}. */
public interface UserChangeRepository {

    UserChange save(UserChange change);
}
