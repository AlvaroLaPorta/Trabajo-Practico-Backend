package ar.edu.debates.debate.feature.mediators.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "curated_mediator", schema = "db_debate")
public class CuratedMediator {
    @Id
    @Column(name = "user_sub", length = 200)
    private String userSub;

    protected CuratedMediator() { }

    public CuratedMediator(String userSub) {
        this.userSub = userSub;
    }

    public String getUserSub() {
        return userSub;
    }
}
