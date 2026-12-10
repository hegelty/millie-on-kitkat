"""Summarize managed calls in an API 24 ART v3 dual-clock method trace."""

import argparse
from collections import defaultdict
from pathlib import Path
import struct

AGENTS = {
    "kr.co.millie.core.crypto.KeyStoreAgent",  # 2.14.3.0
    "kr.co.millie.eink.common.KeyStoreAgent",  # 2.10.0.0
}
WATCH = {
    "kr.co.millie.eink.SplashActivity": {"onCreate", "getSplashViewModel", "getUserViewModel"},
    "kr.co.millie.eink.user.LoginActivity": {"onCreate", "loginButtonPressed", "signInV2"},
    "kr.co.millie.eink.data.source.login.UserRemoteDateSourceImpl": {"signInV2"},
    "kr.co.millie.eink.core.network.dto.auth.LoginRequestKt": {"toLoginRequest"},
    "kr.co.millie.eink.di.AppModule": {"provideKeyStoreAgent"},
    "android.security.keystore.KeyGenParameterSpec$Builder": {"build"},
    "java.security.KeyStore": {"containsAlias", "getEntry"},
    "java.security.KeyPairGenerator": {"generateKeyPair", "genKeyPair"},
    "android.security.keystore.AndroidKeyStoreKeyPairGeneratorSpi": {"generateKeyPair"},
    "javax.crypto.Cipher": {"init", "update", "doFinal", "wrap", "unwrap"},
    "java.security.Signature": {"initSign", "sign"},
}
# Concrete dependencies to compare with the pre-login KeyStoreAgent constructor.
CONSUMERS_2143 = {
    "kr.co.millie.eink.core.data.datasource.UserLocalDataSource": {"<init>", "getUserInfo"},
    "kr.co.millie.eink.core.data.repository.user.UserRepositoryImpl": {"<init>", "getUserData", "login"},
}
USER_STORAGE_TYPES = {
    "kr.co.millie.eink.core.database.UserStorage",
    "kr.co.millie.eink.core.database.dao.UserInfoDao",
    "kr.co.millie.eink.core.database.dao.UserInfoDao_Impl",
    "kr.co.millie.eink.core.database.entity.UserInfoEntity",
}
# Include driver calls only while the current thread is inside the user storage/DAO.
SQL_READ_METHODS = {
    "androidx.room.driver.SupportSQLiteConnection": {"prepare"},
    "android.database.sqlite.SQLiteConnection": {"nativePrepareStatement", "executeForCursorWindow"},
    "net.zetetic.database.sqlcipher.SQLiteConnection": {"nativePrepareStatement", "executeForCursorWindow"},
}
SESSION_ACTIVITIES = {
    "kr.co.millie.eink.bookshelf.BookshelfActivity",
    "kr.co.millie.eink.epub.EPubViewActivity",
}
AGENT_OPERATIONS = {agent + "." + op for agent in AGENTS for op in ("encrypt", "decrypt")}
EVENT = struct.Struct("<HIII")  # thread, method ID and action, CPU time, wall time


def summarize(path, include_consumers=False, include_policy=False, include_session=False, agent_calls=False,
              user_storage=False):
    with path.open("rb") as trace:
        selected = {}
        method_names = {}
        operation_ids = set()
        storage_ids = set()
        sql_reads = {}
        section = None
        metadata = {}
        for line in trace:
            line = line.rstrip(b"\n").decode("utf-8", errors="replace")
            if line == "*end":
                break
            if line.startswith("*"):
                section = line
            elif section == "*methods":
                number, owner, method = line.split("\t")[:3]
                mid = int(number, 16)
                if include_session or agent_calls:
                    method_names[mid] = owner + "." + method
                if agent_calls and owner in AGENTS and method in ("encrypt", "decrypt"):
                    operation_ids.add(mid)
                if user_storage and owner.partition("$")[0] in USER_STORAGE_TYPES:
                    storage_ids.add(mid)
                if user_storage and method in SQL_READ_METHODS.get(owner, ()):
                    sql_reads[mid] = owner + "." + method
                if (owner.partition("$")[0] in AGENTS
                        or (include_policy and owner == "android.security.keystore.KeyGenParameterSpec$Builder")
                        or (include_session and owner in SESSION_ACTIVITIES and method in {"onCreate", "onResume"})
                        or method in WATCH.get(owner, ())
                        or (user_storage and (owner.partition("$")[0] in USER_STORAGE_TYPES
                                              or owner.partition("$")[0] in CONSUMERS_2143))
                        or (include_consumers and method in CONSUMERS_2143.get(owner, ()))
                        or (owner.startswith("kr.co.millie.") and method == "getUserInfoUseCase")
                        or (owner.endswith(".HiltViewModelFactory") and method == "create")):
                    selected[mid] = owner + "." + method
            elif section == "*version" and "=" in line:
                key, value = line.split("=", 1)
                metadata[key] = value

        binary = trace.read()
    if metadata.get("clock") != "dual" or metadata.get("data-file-overflow") != "false":
        raise ValueError("Expected a dual-clock trace without buffer overflow")
    if len(binary) < 18:
        raise ValueError("Missing binary trace header")
    magic, version, offset, _, record_size = struct.unpack_from("<4sHHQH", binary)
    if magic != b"SLOW" or version != 3 or record_size != EVENT.size or not 18 <= offset <= len(binary):
        raise ValueError("Unsupported ART trace header")
    events = memoryview(binary)[offset:]
    if len(events) != int(metadata["num-method-calls"]) * EVENT.size:
        raise ValueError("Incomplete trace")

    stacks = defaultdict(list)
    counts = defaultdict(int)
    first = {}
    for tid, encoded, _, wall_us in EVENT.iter_unpack(events):
        mid, action = encoded & ~3, encoded & 3
        stack = stacks[tid]
        if action == 0:
            driver_read = mid in sql_reads and any(p in storage_ids for p in stack)
            if mid in selected or driver_read or (agent_calls and stack and stack[-1] in operation_ids):
                name = selected.get(mid) or sql_reads.get(mid) or method_names[mid]
                parents = tuple(selected[p] for p in stack if p in selected)
                if (include_session and name in AGENT_OPERATIONS
                        and stack and stack[-1] not in selected):
                    parents += (method_names[stack[-1]],)
                key = name, parents
                counts[key] += 1
                first[key] = min(wall_us, first.get(key, wall_us))
            stack.append(mid)
        elif action in (1, 2):
            # Recording can start or stop while a thread is already in a method.
            if stack and stack.pop() != mid:
                raise ValueError("Inconsistent method nesting")
        else:
            raise ValueError("Invalid method action")

    print(f"pid={metadata['pid']} duration_us={metadata['elapsed-time-usec']} "
          f"records={metadata['num-method-calls']}")
    print("first_wall_us\tentries\tmethod\tselected_ancestors")
    for key in sorted(counts, key=first.get):
        name, parents = key
        print(first[key], counts[key], name, " > ".join(parents), sep="\t")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("trace", type=Path)
    parser.add_argument("--key-consumers", action="store_true",
                        help="include 2.14.3 repository and local data source calls")
    parser.add_argument("--key-policy", action="store_true",
                        help="include spec builder calls and their observed ancestors (no values)")
    parser.add_argument("--session", action="store_true",
                        help="include bookshelf/reader lifecycle and the immediate caller of agent encrypt/decrypt")
    parser.add_argument("--agent-calls", action="store_true",
                        help="include methods called directly by agent encrypt/decrypt (names only)")
    parser.add_argument("--user-storage", action="store_true",
                        help="include user repository, local data source, Room storage, DAO and entity method names")
    args = parser.parse_args()
    summarize(args.trace, args.key_consumers, args.key_policy, args.session, args.agent_calls, args.user_storage)
