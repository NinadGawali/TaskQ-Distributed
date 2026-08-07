package com.taskq.worker.heartbeat;

import oshi.SystemInfo;
import oshi.hardware.CentralProcessor;
import oshi.hardware.GlobalMemory;
import oshi.software.os.FileSystem;
import oshi.software.os.OSFileStore;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Samples host CPU/memory/disk via OSHI, reported in every heartbeat
 * (docs/05-sequence-flows.md, Heartbeat Flow). Disk usage picks the file store with the most
 * total space as a reasonable single-number approximation for a worker EC2 instance that
 * typically has one meaningful volume — see docs/09-docker-jobs.md for how that capacity
 * relates to resource limits enforced per container.
 */
@Component
public class ResourceMonitor {

    private final SystemInfo systemInfo = new SystemInfo();
    private long[] previousCpuTicks;

    public ResourceSnapshot sample() {
        CentralProcessor processor = systemInfo.getHardware().getProcessor();
        if (previousCpuTicks == null) {
            previousCpuTicks = processor.getSystemCpuLoadTicks();
        }
        double cpuUsagePct = processor.getSystemCpuLoadBetweenTicks(previousCpuTicks) * 100.0;
        previousCpuTicks = processor.getSystemCpuLoadTicks();

        GlobalMemory memory = systemInfo.getHardware().getMemory();
        double memoryUsagePct = memory.getTotal() == 0 ? 0.0
                : 100.0 * (memory.getTotal() - memory.getAvailable()) / memory.getTotal();

        double diskUsagePct = sampleDiskUsage();

        return new ResourceSnapshot(round(cpuUsagePct), round(memoryUsagePct), round(diskUsagePct));
    }

    private double sampleDiskUsage() {
        FileSystem fileSystem = systemInfo.getOperatingSystem().getFileSystem();
        List<OSFileStore> stores = fileSystem.getFileStores();
        return stores.stream()
                .max((a, b) -> Long.compare(a.getTotalSpace(), b.getTotalSpace()))
                .filter(store -> store.getTotalSpace() > 0)
                .map(store -> 100.0 * (store.getTotalSpace() - store.getUsableSpace()) / store.getTotalSpace())
                .orElse(0.0);
    }

    private double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
