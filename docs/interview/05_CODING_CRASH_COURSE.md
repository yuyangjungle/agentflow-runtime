# Java Coding 一日生存线

这不是一天掌握算法，而是把“完全写不出”提升到“能澄清、写出主干、自己测例、解释复杂度”。远程 coding 最忌沉默和直接让 AI 代写。

## 面试 coding 固定流程

每题按以下顺序说出来：

1. 复述输入、输出、边界，确认是否有 null/重复/溢出。
2. 先给暴力思路和复杂度，证明理解问题。
3. 找重复计算或需要快速查询的状态，选择哈希、双指针、栈、队列、堆或 DP。
4. 先写方法签名和主循环，再补边界。
5. 手算至少三个 case：正常、最小、极端/重复。
6. 报时间和空间复杂度。

卡住时说：

> 我先写一个正确的 O(n²) 版本，再看是否能用 HashMap 消掉内层查找。

不要说“我代码很差”或长时间不讲话。

## 必须会写的 Java 骨架

```java
import java.util.*;

public class Solution {
    public int solve(int[] nums) {
        if (nums == null || nums.length == 0) {
            return 0;
        }
        // invariant: ...
        return 0;
    }
}
```

常用 API：

```java
Map<Integer, Integer> map = new HashMap<>();
map.put(key, value);
map.getOrDefault(key, 0);
map.containsKey(key);

Set<Integer> set = new HashSet<>();
Deque<Integer> stack = new ArrayDeque<>();
Queue<Integer> queue = new ArrayDeque<>();
PriorityQueue<Integer> minHeap = new PriorityQueue<>();
PriorityQueue<Integer> maxHeap = new PriorityQueue<>(Comparator.reverseOrder());

Arrays.sort(nums);
Collections.sort(list);
```

## 题型 1：Two Sum（哈希）

思路：遍历当前值 x，查询 `target - x` 是否出现；再把 x 放入 map，避免同一元素用两次。

```java
public int[] twoSum(int[] nums, int target) {
    Map<Integer, Integer> seen = new HashMap<>();
    for (int i = 0; i < nums.length; i++) {
        int need = target - nums[i];
        if (seen.containsKey(need)) {
            return new int[]{seen.get(need), i};
        }
        seen.put(nums[i], i);
    }
    return new int[0];
}
```

复杂度 O(n) 时间、O(n) 空间。

追问：若整数可能溢出，用 long 计算 need。

## 题型 2：最长无重复子串（滑动窗口）

不变量：窗口 `[left, right]` 内无重复字符。

```java
public int lengthOfLongestSubstring(String s) {
    Map<Character, Integer> last = new HashMap<>();
    int left = 0;
    int best = 0;
    for (int right = 0; right < s.length(); right++) {
        char c = s.charAt(right);
        if (last.containsKey(c)) {
            left = Math.max(left, last.get(c) + 1);
        }
        last.put(c, right);
        best = Math.max(best, right - left + 1);
    }
    return best;
}
```

关键：`left` 只能右移，所以要 `Math.max`。

## 题型 3：合并区间（排序）

先按 start 排序；若新区间 start <= 当前 end 就合并，否则输出当前。

```java
public int[][] merge(int[][] intervals) {
    if (intervals.length <= 1) return intervals;
    Arrays.sort(intervals, Comparator.comparingInt(a -> a[0]));
    List<int[]> result = new ArrayList<>();
    int[] current = intervals[0].clone();
    for (int i = 1; i < intervals.length; i++) {
        if (intervals[i][0] <= current[1]) {
            current[1] = Math.max(current[1], intervals[i][1]);
        } else {
            result.add(current);
            current = intervals[i].clone();
        }
    }
    result.add(current);
    return result.toArray(new int[result.size()][]);
}
```

复杂度 O(n log n)。

## 题型 4：有效括号（栈）

```java
public boolean isValid(String s) {
    Map<Character, Character> pairs = Map.of(')', '(', ']', '[', '}', '{');
    Deque<Character> stack = new ArrayDeque<>();
    for (char c : s.toCharArray()) {
        if (!pairs.containsKey(c)) {
            stack.push(c);
        } else if (stack.isEmpty() || stack.pop() != pairs.get(c)) {
            return false;
        }
    }
    return stack.isEmpty();
}
```

## 题型 5：二叉树层序遍历（BFS）

```java
public List<List<Integer>> levelOrder(TreeNode root) {
    List<List<Integer>> result = new ArrayList<>();
    if (root == null) return result;
    Queue<TreeNode> queue = new ArrayDeque<>();
    queue.offer(root);
    while (!queue.isEmpty()) {
        int size = queue.size();
        List<Integer> level = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            TreeNode node = queue.poll();
            level.add(node.val);
            if (node.left != null) queue.offer(node.left);
            if (node.right != null) queue.offer(node.right);
        }
        result.add(level);
    }
    return result;
}
```

关键：先记录当前层 size。

## 题型 6：反转链表

```java
public ListNode reverseList(ListNode head) {
    ListNode previous = null;
    ListNode current = head;
    while (current != null) {
        ListNode next = current.next;
        current.next = previous;
        previous = current;
        current = next;
    }
    return previous;
}
```

手算 0、1、2 个节点。

## 题型 7：LRU Cache（系统岗常见）

目标：get/put O(1)。数据结构是 HashMap + 双向链表。Map 定位节点，链表维护最近使用顺序；读写都移动到头部，淘汰尾部。

如果当天写不熟，至少能完整讲结构和操作，不要用 `LinkedHashMap` 糊弄所有追问。若允许标准库，可以说明它能简化实现：

```java
new LinkedHashMap<>(capacity, 0.75f, true)
```

但面试官要求手写时仍要写节点和链表操作。

## 题型 8：生产者消费者

优先用 `BlockingQueue`，不要手写 wait/notify：

```java
BlockingQueue<Task> queue = new ArrayBlockingQueue<>(1000);

// producer
if (!queue.offer(task, 100, TimeUnit.MILLISECONDS)) {
    // reject / retry / persist backlog
}

// consumer
while (!Thread.currentThread().isInterrupted()) {
    Task task = queue.take();
    process(task);
}
```

追问：为什么有界、如何停机、process 异常怎么办、是否需要 ack。

## 项目相关现场题：实现原子 claim

不要先写 Java 锁，先说明共享数据库 CAS：

```sql
UPDATE agent_task
SET status = 'RUNNING', updated_at = ?
WHERE task_id = ? AND status = 'QUEUED';
```

Java 检查 update rows：

```java
int rows = jdbcTemplate.update(sql, ...);
return rows == 1;
```

## 项目相关现场题：指数退避

```java
long multiplier = 1L << Math.min(attempt, 6);
long delayMs = Math.min(5_000, 100 * multiplier);
```

生产上增加 jitter，避免大量客户端同一时刻重试形成惊群：

```text
delay = random(0, min(cap, base * 2^attempt))
```

## 90 分钟训练表

1. 15 分钟：Two Sum + 有效括号。
2. 15 分钟：最长无重复子串。
3. 15 分钟：合并区间。
4. 15 分钟：反转链表 + BFS。
5. 15 分钟：口述 LRU。
6. 15 分钟：不看答案重写 Two Sum、滑动窗口、原子 claim。

## 自测标准

每题必须能回答：

- 核心不变量是什么？
- 为什么数据结构合适？
- 时间/空间复杂度？
- null、空、一个元素、重复、溢出怎么处理？
- 如果数据量很大或并发会怎样？
