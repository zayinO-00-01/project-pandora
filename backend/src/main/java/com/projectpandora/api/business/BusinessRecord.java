package com.projectpandora.api.business;
import jakarta.persistence.*;
import java.time.*;
@Entity @Table(name="business_records",uniqueConstraints=@UniqueConstraint(columnNames={"owner_id","request_id"}))
public class BusinessRecord {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
 @Column(name="owner_id",nullable=false) public Long ownerId;
 @Column(name="request_id",nullable=false,length=80) public String requestId;
 @Column(nullable=false,length=16) public String kind;
 @Column(nullable=false,length=80) public String title;
 @Column(nullable=false,length=200) public String subtitle;
 @Column(nullable=false,columnDefinition="TEXT") public String detail;
 public LocalDate activityDate;
 @Column(nullable=false,length=16) public String status="pending";
 @Version public long revision;
 @Column(nullable=false) public Instant createdAt=Instant.now();
 public Instant confirmedAt;
 public Long confirmedBy;
}
