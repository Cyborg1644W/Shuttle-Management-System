package com.shuttle.server.service;

import com.shuttle.common.ShiftRecord;
import com.shuttle.common.ShuttleUnit;
import com.shuttle.common.Worker;
import com.shuttle.server.ApiException;
import com.shuttle.server.Csv;
import com.shuttle.server.Log;
import com.shuttle.server.Repositories;
import com.shuttle.server.repository.ShuttleRepository;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.shuttle.server.Csv.str;
public class FleetService {

    public static List<Map<String, Object>> list() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (ShuttleUnit s : Repositories.shuttles().getAllShuttles()) {
            out.add(toRow(s));
        }
        return out;
    }

    public static Map<String, Object> get(String shuttleId) {
        return toRow(find(shuttleId));
    }

    public static String operationalStatus(String shuttleId) {
        return statusFor(Repositories.shifts().findActiveByShuttleId(shuttleId).orElse(null));
    }

    private static String statusFor(ShiftRecord activeShift) {
        return activeShift == null ? ShuttleRepository.STATUS_AVAILABLE : ShuttleRepository.STATUS_IN_SERVICE;
    }

    public static Map<String, Object> toRow(ShuttleUnit s) {
        ShiftRecord shift = Repositories.shifts().findActiveByShuttleId(s.getShuttleId()).orElse(null);
        String driverId = shift == null ? "" : shift.getDriverId();
        String driverName = Repositories.workers().findById(driverId).map(Worker::getFullName).orElse("");
        Map<String, Object> m = Csv.obj(
                "shuttleId", s.getShuttleId(),
                "plateNumber", s.getPlateNumber(),
                "capacity", s.getCapacity(),
                "vehicleModel", s.getVehicleModel(),
                "status", statusFor(shift),
                "driverId", driverId,
                "driverName", driverName,
                "shiftId", shift == null ? "" : shift.getShiftId(),
                "shiftStartTime", shift == null ? "" : shift.getStartTime());

        long now = System.currentTimeMillis();
        TrackingService.Position p = TrackingService.get(s.getShuttleId());
        long freshness = TrackingService.liveMillisRemaining(p, shift, now);
        if (freshness == 0) p = null;
        m.put("latitude", p == null ? "" : p.latitude);
        m.put("longitude", p == null ? "" : p.longitude);
        m.put("speedKmh", p == null ? "" : p.speedKmh);
        m.put("positionTime", p == null ? "" : p.deviceTime);
        m.put("ageSeconds", p == null ? "" : Math.max(0, (now - p.deviceTime) / 1000));
        m.put("positionTtlMillis", p == null ? "" : freshness);
        return m;
    }

    public static ShuttleUnit add(Map<String, Object> body) throws IOException {
        synchronized (Repositories.LOCK) {
            if (body.containsKey("status") || body.containsKey("currentStatus")) {
                throw new ApiException(400, "Shuttle status follows its active shift");
            }
            String id = str(body, "shuttleId").trim();
            String plate = str(body, "plateNumber").trim();
            long capacity = Csv.lng(body, "capacity");
            String model = str(body, "vehicleModel").trim();
            if (id.isEmpty() || id.indexOf(' ') >= 0) {
                throw new ApiException(400, "shuttleId can't be empty or contain spaces");
            }
            if (plate.isEmpty()) {
                throw new ApiException(400, "plateNumber is required");
            }
            if (model.length() > 80 || model.chars().anyMatch(Character::isISOControl)
                    || (body.containsKey("vehicleModel") && model.isBlank())) {
                throw new ApiException(400, "Enter a vehicle model of up to 80 characters");
            }
            if (capacity < 0 || capacity > Integer.MAX_VALUE || (capacity == 0 && model.isBlank())) {
                throw new ApiException(400, "Enter a vehicle model or a positive seating capacity");
            }
            if (Repositories.shuttles().existsById(id)) {
                throw new ApiException(409, "This shuttle ID already exists");
            }
            ShuttleUnit s = new ShuttleUnit();
            s.setShuttleId(id);
            s.setPlateNumber(plate);
            s.setCapacity((int) capacity);
            s.setVehicleModel(model);
            s.setCurrentStatus(ShuttleRepository.STATUS_AVAILABLE);
            Repositories.shuttles().saveShuttle(s);
            Log.audit("Shuttle added: " + id);
            return s;
        }
    }

    public static void remove(String shuttleId) throws IOException {
        synchronized (Repositories.LOCK) {
            ShuttleUnit s = find(shuttleId);
            if (Repositories.shifts().findActiveByShuttleId(s.getShuttleId()).isPresent()) {
                throw new ApiException(409, "This shuttle is in service");
            }
            for (Worker w : Repositories.workers().getAllWorkers()) {
                if (w instanceof com.shuttle.common.Driver
                        && s.getShuttleId().equals(((com.shuttle.common.Driver) w).getAssignedShuttleId())) {
                    throw new ApiException(409, "A driver is still assigned to this shuttle");
                }
            }
            Repositories.shuttles().deleteShuttle(s.getShuttleId());
            Log.audit("Shuttle removed: " + s.getShuttleId());
        }
    }

    private static ShuttleUnit find(String shuttleId) {
        return Repositories.shuttles().findById(shuttleId == null ? "" : shuttleId)
                .orElseThrow(() -> new ApiException(404, "Shuttle not found"));
    }
}
