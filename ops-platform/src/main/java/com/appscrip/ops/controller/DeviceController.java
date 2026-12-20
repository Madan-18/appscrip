package com.appscrip.ops.controller;

import com.appscrip.ops.dto.request.DeviceRegisterRequest;
import com.appscrip.ops.dto.response.DeviceResponse;
import com.appscrip.ops.service.DeviceService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/devices")
public class DeviceController {

    private final DeviceService deviceService;

    public DeviceController(DeviceService deviceService) {
        this.deviceService = deviceService;
    }

    @GetMapping
    public List<DeviceResponse> listAll() {
        return deviceService.listAll();
    }

    @GetMapping("/{deviceId}")
    public DeviceResponse getById(@PathVariable String deviceId) {
        return deviceService.getById(deviceId);
    }

    @PostMapping
    public ResponseEntity<DeviceResponse> register(@Valid @RequestBody DeviceRegisterRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(deviceService.registerOrUpdate(request));
    }
}
