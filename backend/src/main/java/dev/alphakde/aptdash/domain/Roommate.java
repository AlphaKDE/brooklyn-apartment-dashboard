package dev.alphakde.aptdash.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.validation.constraints.NotBlank;

@Entity
public class Roommate {
    @Id
    @GeneratedValue
    public Long id;

    @NotBlank
    public String name;
    public String contact;
    public Integer budget;
    public String moveDate;
    public String status = "lead"; // lead, chatted, met, confirmed, passed
    @Column(length = 4000)
    public String notes = "";
}
