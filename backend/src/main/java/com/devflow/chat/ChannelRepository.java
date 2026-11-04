package com.devflow.chat;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

interface ChannelRepository extends JpaRepository<Channel, String> {

    List<Channel> findByProjectIdOrderByCreatedAtAsc(String projectId);

    boolean existsByProjectIdAndProjectGroupTrue(String projectId);
}
