// Run in the rendered application's browser context after each navigation or resize.
(() => {
    const box = selector => document.querySelector(selector).getBoundingClientRect();
    const check = (condition, message) => {
        if (!condition) throw new Error(message);
    };
    const root = document.documentElement;
    const main = box("main");
    const side = box("#sidebar");
    check(root.scrollWidth <= root.clientWidth, "Page overflows horizontally");
    check(main.right === root.clientWidth, "Workspace does not reach right edge");
    if (matchMedia("(min-width: 761px)").matches) {
        const width = document.body.classList.contains("rail") ? 80 : 228;
        check(side.left === 0 && side.width === width, "Incorrect sidebar placement or width");
        check(main.left === width && main.width === root.clientWidth - width && main.top + scrollY === 0,
            "Workspace outside expected desktop grid cell");
        check(!box("#menu").width && !box("#shade").width, "Mobile controls taking desktop space");
    } else {
        check(main.left === 0 && box("#menu").width, "Mobile workspace or menu missing");
        const open = document.body.classList.contains("menu-open");
        check(Boolean(side.width) === open && Boolean(box("#shade").width) === open,
            "Mobile overlay visibility inconsistent");
    }
    if (!document.querySelector("#history").hidden) {
        const controls = ["#compare-base", "#compare-target", "#compare-run"].map(box);
        controls.forEach((a, index) => {
            check(a.width && a.left >= main.left && a.right <= main.right, "Comparison control clipped");
            for (const b of controls.slice(index + 1)) {
                check(a.right <= b.left || b.right <= a.left || a.bottom <= b.top || b.bottom <= a.top,
                    "Comparison controls overlap");
            }
        });
    }
    return true;
})();
