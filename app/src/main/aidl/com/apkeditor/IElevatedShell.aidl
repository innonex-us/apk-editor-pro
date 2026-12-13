package com.apkeditor;

interface IElevatedShell {
    void destroy() = 16777114;
    String exec(String command) = 1;
}
