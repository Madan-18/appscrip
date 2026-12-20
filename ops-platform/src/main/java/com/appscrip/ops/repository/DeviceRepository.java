package com.appscrip.ops.repository;

import com.appscrip.ops.domain.enums.DeviceStatus;
import com.appscrip.ops.domain.model.Device;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DeviceRepository extends JpaRepository<Device, String> {
    List<Device> findByStatus(DeviceStatus status);
    long countByStatus(DeviceStatus status);
    List<Device> findAllByOrderByDeviceIdAsc();
}
