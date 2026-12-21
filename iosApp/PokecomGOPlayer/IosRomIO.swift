import Foundation
import CryptoKit
import zlib
import PgpPlayer

struct RomFailure: LocalizedError {
    let message: String
    var errorDescription: String? { message }
}

/// Bounded ZIP v1 subset for pgrom: stored/raw-deflate, central directory, no encryption/ZIP64.
/// Entries stay in memory; names are never used as filesystem destinations.
enum RomArchive {
    static let maximumBytes = 32 * 1024 * 1024
    static let maximumEntryBytes = 16 * 1024 * 1024
    static func read(_ data: Data) throws -> [String: Data] {
        guard data.count >= 22, data.count <= maximumBytes else { throw RomFailure(message: playerText.packageSize) }
        func word(_ offset: Int, _ bytes: Int = 2) throws -> Int {
            guard offset >= 0, offset <= data.count - bytes else { throw RomFailure(message: playerText.zipTruncated) }
            return (0..<bytes).reduce(0) { $0 | Int(data[offset + $1]) << (8 * $1) }
        }
        var end: Int?
        for offset in stride(from: data.count - 22, through: max(0, data.count - 65_557), by: -1) {
            if try word(offset, 4) == 0x06054b50, offset + 22 + (try word(offset + 20)) == data.count { end = offset; break }
        }
        guard let end, try word(end + 4) == 0, try word(end + 6) == 0 else { throw RomFailure(message: playerText.splitZip) }
        let count = try word(end + 10), centralSize = try word(end + 12, 4), central = try word(end + 16, 4)
        guard count > 0, count <= 128, try word(end + 8) == count, central + centralSize == end else {
            throw RomFailure(message: playerText.zipEntries)
        }
        var cursor = central, expanded = 0, names = Set<String>(), files: [String: Data] = [:]
        var spans: [Range<Int>] = []
        for _ in 0..<count {
            guard cursor <= end - 46, try word(cursor, 4) == 0x02014b50 else { throw RomFailure(message: playerText.zipDirectory) }
            let flags = try word(cursor + 8), method = try word(cursor + 10), checksum = try word(cursor + 16, 4)
            let packed = try word(cursor + 20, 4), size = try word(cursor + 24, 4)
            let nameSize = try word(cursor + 28), extra = try word(cursor + 30), comment = try word(cursor + 32)
            let local = try word(cursor + 42, 4), attrs = try word(cursor + 38, 4)
            guard flags & ~0x080e == 0, method == 0 || method == 8,
                  size <= maximumEntryBytes, expanded + size <= maximumBytes,
                  local < central, try word(cursor + 34) == 0,
                  (attrs >> 16) & 0xf000 != 0xa000,
                  cursor + 46 + nameSize + extra + comment <= end else { throw RomFailure(message: playerText.zipUnsupported) }
            let nameBytes = data.subdata(in: cursor + 46..<cursor + 46 + nameSize)
            guard let name = String(data: nameBytes, encoding: .utf8), safeName(name), names.insert(name).inserted else {
                throw RomFailure(message: playerText.zipPath)
            }
            guard try word(local, 4) == 0x04034b50, try word(local + 6) == flags, try word(local + 8) == method else {
                throw RomFailure(message: playerText.zipHeader)
            }
            let localNameSize = try word(local + 26), localExtra = try word(local + 28)
            let start = local + 30 + localNameSize + localExtra
            guard start <= central, packed <= central - start, local + 30 + localNameSize <= central,
                  data.subdata(in: local + 30..<local + 30 + localNameSize) == nameBytes else { throw RomFailure(message: playerText.zipEntryTruncated) }
            if flags & 8 == 0 {
                guard try word(local + 14, 4) == checksum, try word(local + 18, 4) == packed, try word(local + 22, 4) == size else {
                    throw RomFailure(message: playerText.zipMismatch)
                }
            }
            let span = local..<start + packed
            guard !spans.contains(where: { $0.overlaps(span) }) else { throw RomFailure(message: playerText.zipDuplicate) }
            spans.append(span)
            let payload = data.subdata(in: start..<start + packed)
            let bytes = try method == 0 ? payload : inflateRaw(payload, size: size)
            guard bytes.count == size, crc(bytes) == UInt32(checksum) else { throw RomFailure(message: playerText.zipCrc) }
            if name.hasSuffix("/") {
                guard bytes.isEmpty else { throw RomFailure(message: playerText.zipDirectoryData) }
            } else { files[name] = bytes }
            expanded += size
            cursor += 46 + nameSize + extra + comment
        }
        guard cursor == end else { throw RomFailure(message: playerText.zipDirectoryLength) }
        return files
    }
    private static func safeName(_ name: String) -> Bool {
        let trimmed = name.hasSuffix("/") ? String(name.dropLast()) : name
        return !trimmed.isEmpty && !name.hasPrefix("/") && !name.contains("\\") && !name.contains("\0") &&
            trimmed.split(separator: "/", omittingEmptySubsequences: false).allSatisfy { !$0.isEmpty && $0 != "." && $0 != ".." }
    }
    private static func inflateRaw(_ data: Data, size: Int) throws -> Data {
        var stream = z_stream()
        guard inflateInit2_(&stream, -MAX_WBITS, ZLIB_VERSION, Int32(MemoryLayout<z_stream>.size)) == Z_OK else { throw RomFailure(message: playerText.zipOpen) }
        defer { inflateEnd(&stream) }
        var output = Data(count: max(1, size))
        let result = data.withUnsafeBytes { input in
            output.withUnsafeMutableBytes { out in
                stream.next_in = UnsafeMutablePointer(mutating: input.bindMemory(to: Bytef.self).baseAddress)
                stream.avail_in = uInt(data.count)
                stream.next_out = out.bindMemory(to: Bytef.self).baseAddress
                stream.avail_out = uInt(max(1, size))
                return inflate(&stream, Z_FINISH)
            }
        }
        guard result == Z_STREAM_END, Int(stream.total_out) == size, Int(stream.total_in) == data.count else { throw RomFailure(message: playerText.zipDeflate) }
        return output.prefix(size)
    }
    static func crc(_ data: Data) -> UInt32 {
        data.withUnsafeBytes { UInt32(crc32(0, $0.bindMemory(to: Bytef.self).baseAddress, uInt(data.count))) }
    }
    static func write(_ files: [String: Data]) -> Data {
        var result = Data(), central = Data()
        for name in files.keys.sorted() {
            let bytes = files[name]!, path = Data(name.utf8), offset = result.count, checksum = crc(bytes)
            result.appendLE(0x04034b50, 4); result.appendLE(20, 2); result.appendLE(0x800, 2)
            result.appendLE(0, 2); result.appendLE(0, 2); result.appendLE(0, 2); result.appendLE(Int(checksum), 4)
            result.appendLE(bytes.count, 4); result.appendLE(bytes.count, 4); result.appendLE(path.count, 2); result.appendLE(0, 2)
            result.append(path); result.append(bytes)
            central.appendLE(0x02014b50, 4); central.appendLE(20, 2); central.appendLE(20, 2); central.appendLE(0x800, 2)
            central.appendLE(0, 2); central.appendLE(0, 2); central.appendLE(0, 2); central.appendLE(Int(checksum), 4)
            central.appendLE(bytes.count, 4); central.appendLE(bytes.count, 4); central.appendLE(path.count, 2)
            for _ in 0..<4 { central.appendLE(0, 2) }
            central.appendLE(0, 4); central.appendLE(offset, 4); central.append(path)
        }
        let offset = result.count
        result.append(central); result.appendLE(0x06054b50, 4); result.appendLE(0, 2); result.appendLE(0, 2)
        result.appendLE(files.count, 2); result.appendLE(files.count, 2); result.appendLE(central.count, 4); result.appendLE(offset, 4); result.appendLE(0, 2)
        return result
    }
}

extension Data {
    fileprivate mutating func appendLE(_ value: Int, _ count: Int) {
        for byte in 0..<count { append(UInt8(truncatingIfNeeded: value >> (8 * byte))) }
    }
    var kotlinBytes: KotlinByteArray {
        let result = KotlinByteArray(size: Int32(count))
        for (index, byte) in enumerated() { result.set(index: Int32(index), value: Int8(bitPattern: byte)) }
        return result
    }
    init(kotlin: KotlinByteArray) {
        self.init((0..<kotlin.size).map { UInt8(bitPattern: kotlin.get(index: $0)) })
    }
    var sha256: String { SHA256.hash(data: self).map { String(format: "%02x", $0) }.joined() }
}

struct RomManifest: Codable {
    struct Component: Codable { let id: String; let role: String; let file: String; let size: Int; let sha256: String }
    let format: String
    let formatVersion: Int
    let machineId: String
    let title: String?
    let components: [Component]
}
struct ReadRom {
    let sourceName: String
    let legacy: Data?
    let manifest: RomManifest?
    let files: [String: Data]
    let unlistedCount: Int
}
struct PreparedRom {
    let player: ApplePlayerFacade
    let archive: Data
    let sourceName: String
    let unlistedCount: Int
}

enum IosRomCodec {
    static func read(url: URL) throws -> ReadRom {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        return try read(bytes: boundedRead(url), name: url.lastPathComponent)
    }
    static func boundedRead(_ url: URL) throws -> Data {
        let handle = try FileHandle(forReadingFrom: url)
        defer { try? handle.close() }
        var result = Data()
        while let chunk = try handle.read(upToCount: 65_536), !chunk.isEmpty {
            guard result.count + chunk.count <= RomArchive.maximumBytes else { throw RomFailure(message: playerText.romSize) }
            result.append(chunk)
        }
        return result
    }
    static func read(bytes: Data, name: String) throws -> ReadRom {
        if bytes.count == 0x8000 || bytes.count == 0x10000, !bytes.starts(with: [0x50, 0x4b]) {
            return ReadRom(sourceName: name, legacy: bytes, manifest: nil, files: [:], unlistedCount: 0)
        }
        let files = try RomArchive.read(bytes)
        guard let json = files["manifest.json"] else { throw RomFailure(message: playerText.noManifest) }
        guard let fields = try JSONSerialization.jsonObject(with: json) as? [String: Any],
              Set(fields.keys).isSubset(of: ["format", "formatVersion", "machineId", "title", "components"]),
              let components = fields["components"] as? [[String: Any]],
              components.allSatisfy({ Set($0.keys).isSubset(of: ["id", "role", "file", "size", "sha256"]) }) else {
            throw RomFailure(message: playerText.manifestError)
        }
        let manifest = try JSONDecoder().decode(RomManifest.self, from: json)
        guard AppleMachineCatalog.shared.find(id: manifest.machineId) != nil else { throw RomFailure(message: playerText.unsupportedRom) }
        let keys = Set(manifest.components.map(\.file))
        let listed = files.filter { keys.contains($0.key) }
        return ReadRom(sourceName: name, legacy: nil, manifest: manifest, files: listed,
                       unlistedCount: files.keys.filter { $0 != "manifest.json" && !keys.contains($0) }.count)
    }
    @MainActor static func prepare(_ input: ReadRom, machineId: String = AppleMachineCatalog.shared.defaultMachine.id, ramUnlocked: Bool = false) throws -> PreparedRom {
        let prepared: AppleRomPreparation
        if let legacy = input.legacy { prepared = ApplePlayerFactory.shared.prepareLegacyForMachine(bytes: legacy.kotlinBytes, machineId: machineId) }
        else if let manifest = input.manifest {
            guard manifest.formatVersion >= 0, manifest.formatVersion <= Int(Int32.max),
                  manifest.components.allSatisfy({ $0.size >= 0 && $0.size <= Int(Int32.max) }) else { throw RomFailure(message: playerText.manifestNumber) }
            let native = RomPackageManifest(format: manifest.format, formatVersion: Int32(manifest.formatVersion), machineId: manifest.machineId,
                title: manifest.title, components: manifest.components.map { RomPackageComponentManifest(id: $0.id, role: $0.role, file: $0.file, size: Int32($0.size), sha256: $0.sha256) })
            let entries = input.files.map { AppleRomArchiveEntry(path: $0.key, sha256: $0.value.sha256, bytes: $0.value.kotlinBytes) }
            prepared = ApplePlayerFactory.shared.preparePackageForMachine(manifest: native, entries: entries, machineId: machineId)
        } else { throw RomFailure(message: playerText.romReadError) }
        guard let player = prepared.playerWithRamUnlock(enabled: ramUnlocked), let machineId = prepared.machineId else {
            throw RomFailure(message: prepared.errorMessage ?? playerText.createSessionError)
        }
        let components = prepared.components.map { ($0.id, $0.role, Data(kotlin: $0.doCopyBytes())) }
        let manifest = RomManifest(format: "pgp-rom-package", formatVersion: 1, machineId: machineId, title: nil,
            components: components.map { RomManifest.Component(id: $0.0, role: $0.1, file: "rom/\($0.0).bin", size: $0.2.count, sha256: $0.2.sha256) })
        var files = Dictionary(uniqueKeysWithValues: components.map { ("rom/\($0.0).bin", $0.2) })
        files["manifest.json"] = try JSONEncoder().encode(manifest)
        return PreparedRom(player: player, archive: RomArchive.write(files), sourceName: input.sourceName, unlistedCount: input.unlistedCount)
    }
}

/// One record per machine: package and metadata are committed in one atomic file replacement.
final class IosRomStore: Sendable {
    struct Record: Codable { let version: Int; let machineId: String; let sourceName: String; let archive: Data }
    let root: URL
    let write: @Sendable (Data, URL) throws -> Void
    let machineId: String
    var recordURL: URL { root.appendingPathComponent(machineId + ".json") }
    init(root: URL, machineId: String = AppleMachineCatalog.shared.defaultMachine.id, write: @escaping @Sendable (Data, URL) throws -> Void = { try $0.write(to: $1, options: .atomic) }) {
        precondition(AppleMachineCatalog.shared.find(id: machineId) != nil)
        self.machineId = AppleMachineCatalog.shared.find(id: machineId)!.romId
        self.root = root; self.write = write
    }
    static func applicationStore() -> IosRomStore {
        let root = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("rom-library", isDirectory: true)
        return IosRomStore(root: root)
    }
    func load() throws -> ReadRom? {
        guard FileManager.default.fileExists(atPath: recordURL.path) else { return nil }
        let record = try JSONDecoder().decode(Record.self, from: IosRomCodec.boundedRead(recordURL))
        guard record.version == 1, record.machineId == machineId else { throw RomFailure(message: playerText.invalidRom) }
        let input = try IosRomCodec.read(bytes: record.archive, name: record.sourceName)
        guard input.manifest?.machineId == machineId else { throw RomFailure(message: playerText.wrongModel) }
        return input
    }
    func install(archive: Data, sourceName: String) throws {
        let input = try IosRomCodec.read(bytes: archive, name: sourceName)
        guard input.manifest?.machineId == machineId else { throw RomFailure(message: playerText.wrongDestination) }
        try FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        var directory = root
        var values = URLResourceValues(); values.isExcludedFromBackup = true
        try directory.setResourceValues(values)
        let record = Record(version: 1, machineId: machineId, sourceName: sourceName, archive: archive)
        try write(JSONEncoder().encode(record), recordURL)
    }
    func delete() throws {
        if FileManager.default.fileExists(atPath: recordURL.path) { try FileManager.default.removeItem(at: recordURL) }
    }
}

// File errors stay typed until the presentation layer formats them.
enum ProgramFileError: Error { case unsupportedExtension, tooLarge, invalidAddress, invalidName, emptyBasic, staleSession }
enum ProgramIssue: Error {
    case file(ProgramFileError)
    case shared(PlayerProgramError)
    case io(String)
}
struct ReadProgram {
    let name: String
    let bytes: Data
    let basic: Bool
}
enum IosProgramFiles {
    static let maximumBytes = 2 * 1024 * 1024
    static func read(_ url: URL) throws -> ReadProgram {
        let basic: Bool
        switch url.pathExtension.lowercased() {
        case "bas": basic = true
        case "dmp", "hex", "ihx": basic = false
        default: throw ProgramFileError.unsupportedExtension
        }
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        let handle = try FileHandle(forReadingFrom: url)
        defer { try? handle.close() }
        var bytes = Data()
        while let chunk = try handle.read(upToCount: 65_536), !chunk.isEmpty {
            guard chunk.count <= maximumBytes - bytes.count else { throw ProgramFileError.tooLarge }
            bytes.append(chunk)
        }
        return ReadProgram(name: url.lastPathComponent, bytes: bytes, basic: basic)
    }
    static func dumpRange(start: String, end: String) -> ClosedRange<Int32>? {
        guard let first = address(start), let last = address(end), first <= last else { return nil }
        return first...last
    }

    static func address(_ text: String) -> Int32? {
        var value = text.trimmingCharacters(in: .whitespacesAndNewlines)
        if value.lowercased().hasPrefix("0x") { value = String(value.dropFirst(2)) }
        guard (1...4).contains(value.count), value.allSatisfy({ $0.isASCII && $0.isHexDigit }) else { return nil }
        return Int32(value, radix: 16)
    }
}
