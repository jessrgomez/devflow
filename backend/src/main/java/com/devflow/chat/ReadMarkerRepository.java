package com.devflow.chat;

import org.springframework.data.jpa.repository.JpaRepository;

interface ReadMarkerRepository extends JpaRepository<ReadMarker, ReadMarker.Key> {
}
